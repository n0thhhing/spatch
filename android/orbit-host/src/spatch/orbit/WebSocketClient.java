package spatch.orbit;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

// A minimal RFC 6455 client for Spotify's dealer: Android has no public WebSocket API, and the host bundles no
// HTTP library. Plain Java only, so the framing can be checked on the JVM.
final class WebSocketClient {
    interface Listener {
        void onOpen();

        void onText(String text);

        void onBinary(byte[] data);

        /** The server closed the connection cleanly. */
        void onClosed();

        /** The upgrade or the connection failed; `status` is the HTTP status of a refused upgrade, else 0. */
        void onFailure(int status, Exception error);
    }

    private static final String ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    // Dealer messages are JSON documents well under a megabyte; anything far larger is a broken stream.
    private static final int MAX_MESSAGE = 16 << 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Socket socket;
    private final OutputStream out;
    private volatile boolean closing;

    private WebSocketClient(Socket socket, OutputStream out) {
        this.socket = socket;
        this.out = out;
    }

    /** Connects on a new thread and reports everything to `listener` from it. */
    static void connect(String url, Map<String, String> headers, Listener listener, Holder holder) {
        Thread reader = new Thread(() -> run(url, headers, listener, holder), "Orbit websocket");
        reader.setDaemon(true);
        reader.start();
    }

    /** Where the open connection is published, so sends and close can reach it. */
    static final class Holder {
        volatile WebSocketClient client;
        volatile boolean cancelled;
    }

    private static void run(String url, Map<String, String> headers, Listener listener, Holder holder) {
        Socket socket = null;
        try {
            URI uri = URI.create(url);
            boolean secure = "wss".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : secure ? 443 : 80;
            if (secure) {
                // Connect plainly first so the connect timeout applies, then layer TLS (with SNI) over it.
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(host, port), 10_000);
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
                ssl.startHandshake();
                // SSLSocket checks the certificate chain but not the name; the platform verifier does that.
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.getSession())) {
                    throw new IOException("certificate does not match " + host);
                }
                socket = ssl;
            } else {
                socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), 10_000);
            }
            if (holder.cancelled) { socket.close(); return; }
            socket.setSoTimeout(0);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();

            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            String key = Base64.getEncoder().encodeToString(nonce);
            String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            StringBuilder request = new StringBuilder()
                    .append("GET ").append(path).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(host).append(port == (secure ? 443 : 80) ? "" : ":" + port).append("\r\n")
                    .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                    .append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                    .append("Sec-WebSocket-Version: 13\r\n");
            for (Map.Entry<String, String> h : headers.entrySet()) request.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
            out.write(request.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
            out.flush();

            String status = line(in);
            String[] parts = status.split(" ");
            int code = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            String accept = null;
            for (String h; !(h = line(in)).isEmpty(); ) {
                int colon = h.indexOf(':');
                if (colon > 0 && h.substring(0, colon).trim().equalsIgnoreCase("Sec-WebSocket-Accept")) accept = h.substring(colon + 1).trim();
            }
            if (code != 101) {
                listener.onFailure(code, new IOException("upgrade refused: " + status));
                return;
            }
            if (!acceptFor(key).equals(accept)) throw new IOException("bad Sec-WebSocket-Accept");

            WebSocketClient client = new WebSocketClient(socket, out);
            holder.client = client;
            if (holder.cancelled) { client.close(); return; }
            listener.onOpen();
            client.readLoop(in, listener);
        } catch (Exception failed) {
            WebSocketClient client = holder.client;
            if (client != null && client.closing) listener.onClosed();
            else listener.onFailure(0, failed);
        } finally {
            if (socket != null) try { socket.close(); } catch (IOException ignored) { /* already closed */ }
        }
    }

    private void readLoop(InputStream in, Listener listener) throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        int messageOpcode = -1;
        while (true) {
            Frame frame = readFrame(in);
            switch (frame.opcode) {
                case 0x0: case 0x1: case 0x2: {
                    if (frame.opcode != 0) {
                        if (messageOpcode != -1) throw new IOException("new message inside a fragmented one");
                        messageOpcode = frame.opcode;
                    } else if (messageOpcode == -1) {
                        throw new IOException("continuation without a message");
                    }
                    if (message.size() + frame.payload.length > MAX_MESSAGE) throw new IOException("message too large");
                    message.write(frame.payload, 0, frame.payload.length);
                    if (frame.fin) {
                        byte[] whole = message.toByteArray();
                        message.reset();
                        if (messageOpcode == 1) listener.onText(new String(whole, StandardCharsets.UTF_8));
                        else listener.onBinary(whole);
                        messageOpcode = -1;
                    }
                    break;
                }
                case 0x8:
                    if (!closing) {
                        closing = true;
                        send(0x8, frame.payload.length >= 2 ? java.util.Arrays.copyOf(frame.payload, 2) : new byte[0]);
                    }
                    listener.onClosed();
                    return;
                case 0x9:
                    send(0xA, frame.payload);
                    break;
                case 0xA:
                    break;
                default:
                    throw new IOException("unknown opcode " + frame.opcode);
            }
        }
    }

    boolean sendText(String text) { return trySend(0x1, text.getBytes(StandardCharsets.UTF_8)); }

    boolean sendBinary(byte[] data) { return trySend(0x2, data); }

    /** Sends a normal close (1000) and drops the connection; the reader then reports onClosed. */
    void close() {
        if (closing) return;
        closing = true;
        trySend(0x8, new byte[]{0x03, (byte) 0xE8});
        try { socket.close(); } catch (IOException ignored) { /* already closed */ }
    }

    private boolean trySend(int opcode, byte[] payload) {
        try {
            send(opcode, payload);
            return true;
        } catch (IOException failed) {
            return false;
        }
    }

    private synchronized void send(int opcode, byte[] payload) throws IOException {
        byte[] mask = new byte[4];
        RANDOM.nextBytes(mask);
        writeFrame(out, opcode, payload, mask);
        out.flush();
    }

    static final class Frame {
        final boolean fin;
        final int opcode;
        final byte[] payload;

        Frame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    /** One complete client frame; clients always mask (RFC 6455 5.3). */
    static void writeFrame(OutputStream out, int opcode, byte[] payload, byte[] mask) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | opcode);
        int n = payload.length;
        if (n < 126) {
            frame.write(0x80 | n);
        } else if (n <= 0xFFFF) {
            frame.write(0x80 | 126);
            frame.write(n >>> 8);
            frame.write(n);
        } else {
            frame.write(0x80 | 127);
            for (int shift = 56; shift >= 0; shift -= 8) frame.write((int) ((long) n >>> shift));
        }
        frame.write(mask, 0, 4);
        for (int i = 0; i < n; i++) frame.write(payload[i] ^ mask[i & 3]);
        frame.writeTo(out);
    }

    static Frame readFrame(InputStream in) throws IOException {
        int b0 = read(in);
        int b1 = read(in);
        boolean fin = (b0 & 0x80) != 0;
        int opcode = b0 & 0x0F;
        long length = b1 & 0x7F;
        if (length == 126) {
            length = ((long) read(in) << 8) | read(in);
        } else if (length == 127) {
            length = 0;
            for (int i = 0; i < 8; i++) length = (length << 8) | read(in);
        }
        if (length < 0 || length > MAX_MESSAGE) throw new IOException("frame too large: " + length);
        byte[] mask = null;
        if ((b1 & 0x80) != 0) {
            mask = new byte[4];
            readFully(in, mask);
        }
        byte[] payload = new byte[(int) length];
        readFully(in, payload);
        if (mask != null) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
        return new Frame(fin, opcode, payload);
    }

    static String acceptFor(String key) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-1").digest((key + ACCEPT_GUID).getBytes(StandardCharsets.US_ASCII));
        return Base64.getEncoder().encodeToString(digest);
    }

    private static int read(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("connection closed");
        return b;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        for (int off = 0; off < buf.length; ) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException("connection closed");
            off += n;
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b; (b = read(in)) != '\n'; ) {
            if (line.size() > 8192) throw new IOException("header line too long");
            if (b != '\r') line.write(b);
        }
        return line.toString("UTF-8");
    }
}
