//! Production helper sources and compile-only Spotify/RxJava signatures.

include!(concat!(env!("OUT_DIR"), "/helpers.rs"));

/// Stand-ins used by javac, never packaged in the helper DEX.
pub const STUBS: &[(&str, &str)] = &[
    ("S_Get.java", include_str!("../../../android/stubs/p/S_Get.java")),
    ("S_Path.java", include_str!("../../../android/stubs/p/S_Path.java")),
    ("S_Headers.java", include_str!("../../../android/stubs/p/S_Headers.java")),
    ("S_Body.java", include_str!("../../../android/stubs/p/S_Body.java")),
    ("S_Post.java", include_str!("../../../android/stubs/p/S_Post.java")),
    ("S_QueryMap.java", include_str!("../../../android/stubs/p/S_QueryMap.java")),
    ("S_HeaderMap.java", include_str!("../../../android/stubs/p/S_HeaderMap.java")),
    ("Action.java", include_str!("../../../android/stubs/io/reactivex/rxjava3/functions/Action.java")),
    ("Consumer.java", include_str!("../../../android/stubs/io/reactivex/rxjava3/functions/Consumer.java")),
    ("Disposable.java", include_str!("../../../android/stubs/io/reactivex/rxjava3/disposables/Disposable.java")),
    ("Observable.java", include_str!("../../../android/stubs/io/reactivex/rxjava3/core/Observable.java")),
    ("Single.java", include_str!("../../../android/stubs/io/reactivex/rxjava3/core/Single.java")),
    (
        "BatchedExtensionResponse.java",
        include_str!(
            "../../../android/stubs/com/spotify/extendedmetadata/proto/BatchedExtensionResponse.java"
        ),
    ),
    (
        "MainViewResponse.java",
        include_str!(
            "../../../android/stubs/com/spotify/searchview/proto/MainViewResponse.java"
        ),
    ),
    (
        "LyricsWrapperResponse.java",
        include_str!(
            "../../../android/stubs/com/spotify/lyrics/serviceretrofit/proto/v3/LyricsWrapperResponse.java"
        ),
    ),
    ("Empty.java", include_str!("../../../android/stubs/com/google/protobuf/Empty.java")),
    ("Playlist4ApiProto.java", include_str!("../../../android/stubs/com/spotify/playlist4/proto/Playlist4ApiProto.java")),
    ("Transport.java", include_str!("../../../android/stubs/com/spotify/esperanto/esperanto/Transport.java")),
];
