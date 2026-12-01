package spatch.orbit;

import static spatch.orbit.OrbitBoot.onCore;
import static spatch.orbit.OrbitBoot.runOnCore;

import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.cosmos.cosmos.Request;
import com.spotify.cosmos.cosmos.Response;
import com.spotify.cosmos.cosmos.ResolveCallback;
import com.spotify.cosmos.cosmosimpl.NativeLifetime;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class ProductStateProbe {
    static final String HOST_KEY = "spatch.host";
    static final String HOST_VALUE = "orbit-fixture";
    private static final String OVERRIDE_VALUE = "orbit-fixture-cancel-check";
    private static final String URI = "sp://esperanto/spotify.product_state.esperanto.proto.ProductState/";
    private static final byte[] EMPTY = new byte[0];

    private ProductStateProbe() {}

    static void requireRoutesAbsent(NativeTimerManagerThreadImpl thread, NativeRouter router, String phase)
            throws Exception {
        try (Exchange read = new Exchange(thread, router, "POST", "GetValues", EMPTY);
                Exchange stream = new Exchange(thread, router, "SUB", "SubValues", EMPTY)) {
            read.requireMissingRoute(phase);
            stream.requireMissingRoute(phase);
        }
    }

    static String verify(NativeTimerManagerThreadImpl thread, NativeRouter router) throws Exception {
        try (Exchange cancelled = new Exchange(thread, router, "SUB", "SubValues", EMPTY);
                Exchange control = new Exchange(thread, router, "SUB", "SubValues", EMPTY)) {
            String initialValue = requireValue(cancelled.await(), HOST_VALUE);
            requireValue(control.await(), HOST_VALUE);
            cancelled.close();
            try {
                setOverride(thread, router);
                requireValue(control.await(), OVERRIDE_VALUE);
            } finally {
                clearOverride(thread, router);
            }
            requireValue(control.await(), HOST_VALUE);
            try (Exchange read = new Exchange(thread, router, "POST", "GetValues", EMPTY)) {
                requireValue(read.await(), HOST_VALUE);
            }
            runOnCore(thread, cancelled::requireNoMoreReplies);
            return HOST_KEY + "=" + initialValue;
        }
    }

    private static void setOverride(NativeTimerManagerThreadImpl thread, NativeRouter router) throws Exception {
        ByteArrayOutputStream entry = new ByteArrayOutputStream();
        ProbeProto.bytes(entry, 1, HOST_KEY.getBytes(StandardCharsets.UTF_8));
        ProbeProto.bytes(entry, 2, OVERRIDE_VALUE.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.bytes(request, 1, entry.toByteArray());
        try (Exchange exchange = new Exchange(thread, router, "POST", "PutOverridesValues", request.toByteArray())) {
            requireEmptyReply(exchange.await());
        }
    }

    private static void clearOverride(NativeTimerManagerThreadImpl thread, NativeRouter router) throws Exception {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        ProbeProto.bytes(request, 1, HOST_KEY.getBytes(StandardCharsets.UTF_8));
        try (Exchange exchange = new Exchange(thread, router, "POST", "DelOverridesValues", request.toByteArray())) {
            requireEmptyReply(exchange.await());
        }
    }

    private static String requireValue(byte[] reply, String expected) throws IOException {
        String actual = ProbeProto.stringMapValue(reply, 1, HOST_KEY);
        if (!expected.equals(actual)) {
            throw new IOException("Orbit returned an unexpected fixture product-state value");
        }
        return actual;
    }

    private static void requireEmptyReply(byte[] reply) throws IOException {
        if (reply.length != 0) throw new IOException("Expected an empty product-state acknowledgment");
    }

    private static final class Exchange implements ResolveCallback, AutoCloseable {
        private final NativeTimerManagerThreadImpl thread;
        private final String method;
        private final BlockingQueue<Object> replies = new LinkedBlockingQueue<>();
        private NativeLifetime lifetime;

        Exchange(NativeTimerManagerThreadImpl thread, NativeRouter router, String action, String method, byte[] body)
                throws Exception {
            this.thread = thread;
            this.method = method;
            Request request = new Request(action, URI + method, body);
            lifetime = (NativeLifetime) Objects.requireNonNull(onCore(thread, () -> router.resolve(request, this)),
                    "Orbit did not return a product-state request lifetime");
        }

        @Override public void onError(Throwable error) { replies.add(error); }
        @Override public void onResolved(Response response) { replies.add(response); }

        byte[] await() throws Exception {
            Response response = awaitResponse();
            if (response.status != 200) throw new IOException(method + " returned Cosmos status " + response.status);
            return response.body == null ? EMPTY : response.body;
        }

        void requireMissingRoute(String phase) throws Exception {
            int status = awaitResponse().status;
            if (status != 404) throw new IOException(method + " returned Cosmos status " + status + " " + phase);
        }

        private Response awaitResponse() throws Exception {
            Object result = replies.poll(5, TimeUnit.SECONDS);
            if (result == null) throw new TimeoutException("Orbit did not reply to " + method);
            if (result instanceof Throwable) throw new IOException("Orbit failed " + method, (Throwable) result);
            return (Response) result;
        }

        void requireNoMoreReplies() {
            if (!replies.isEmpty()) throw new IllegalStateException("Orbit delivered a callback after SubValues cancellation");
        }

        @Override
        public void close() throws Exception {
            if (lifetime == null) return;
            NativeLifetime current = lifetime;
            lifetime = null;
            runOnCore(thread, current::destroy);
        }
    }
}
