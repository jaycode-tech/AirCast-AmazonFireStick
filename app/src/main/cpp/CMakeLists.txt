cmake_minimum_required(VERSION 3.22.1)
project("airplay_jni" LANGUAGES C CXX)

add_library(
    airplay_jni
    SHARED
    AirPlayBridge.cpp
    AirPlayServer.cpp
    crypto/monocypher.c
    crypto/monocypher-ed25519.c
    crypto/aes128_ctr.c
    playfair/hand_garble.c
    playfair/modified_md5.c
    playfair/omg_hax.c
    playfair/playfair.c
    playfair/sap_hash.c
)

target_include_directories(
    airplay_jni
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/crypto
    ${CMAKE_CURRENT_SOURCE_DIR}/playfair
)

find_library(log-lib log)

target_link_libraries(
    airplay_jni
    ${log-lib}
    android
)
