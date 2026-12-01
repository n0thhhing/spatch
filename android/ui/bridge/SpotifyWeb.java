package spatch;

import com.spotify.extendedmetadata.proto.BatchedExtensionResponse;
import com.spotify.playlist4.proto.Playlist4ApiProto;
import com.spotify.searchview.proto.MainViewResponse;
import io.reactivex.rxjava3.core.Single;
import java.util.Map;
import spatch.Http.*;

/**
 * Spotify's own web services, made by the app's webgate (RetrofitMaker.createWebgateService), which adds the access
 * and client tokens. The annotations are Spatch's Http ones; the patcher turns them into Spotify's obfuscated Retrofit
 * annotations (see Http).
 */
public interface SpotifyWeb {
    /** A playlist's items, straight from the playlist service. */
    @GET("playlist/v2/playlist/{playlist_id}")
    @Headers("Accept: application/protobuf")
    Single<Playlist4ApiProto.SelectedListContent> playlist(@Path("playlist_id") String playlistId);

    /** Song, album and artist details: the service the core itself asks (BatchedEntityRequest in, BatchedExtensionResponse out). */
    @POST("extended-metadata/v0/extended-metadata")
    @Headers({ "Accept: application/protobuf", "Content-Type: application/protobuf" })
    Single<BatchedExtensionResponse> extendedMetadata(@Body com.google.protobuf.Empty request);

    /** A song's (time-synced) lyrics: color-lyrics v3, as the lyrics screen asks. */
    @GET("color-lyrics/v3/track/{trackId}")
    @Headers("Accept: application/protobuf")
    Single<com.spotify.lyrics.serviceretrofit.proto.v3.LyricsWrapperResponse> lyrics(@Path("trackId") String trackId);

    /** Catalog search: searchview v3, matching Spotify's own search endpoint. */
    @GET("searchview/v3/search")
    @Headers("Accept: application/protobuf")
    Single<MainViewResponse> search(
        @QueryMap Map<String, String> params,
        @HeaderMap Map<String, String> headers
    );
}
