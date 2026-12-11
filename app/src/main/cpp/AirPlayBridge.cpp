#include "AirPlayBridge.h"
#include "AirPlayServer.hpp"

#include <jni.h>
#include <memory>
#include <string>
#include <vector>

namespace {

class JniAirPlayListener : public AirPlayEventListener {
public:
    JniAirPlayListener(JavaVM* vm, jobject callbackGlobalRef)
        : vm_(vm), callbackRef_(callbackGlobalRef) {
        JNIEnv* env = nullptr;
        if (vm_->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) {
            jclass cls = env->GetObjectClass(callbackRef_);
            onPlayMediaMethod_ = env->GetMethodID(cls, "onPlayMedia", "(Ljava/lang/String;D)V");
            onShowPhotoMethod_ = env->GetMethodID(cls, "onShowPhoto", "([B)V");
            onSetRateMethod_ = env->GetMethodID(cls, "onSetRate", "(D)V");
            onSeekMethod_ = env->GetMethodID(cls, "onSeek", "(D)V");
            onStopMethod_ = env->GetMethodID(cls, "onStop", "()V");
            onMirrorStartMethod_ = env->GetMethodID(cls, "onMirrorStart", "(II)V");
            onMirrorVideoFrameMethod_ = env->GetMethodID(cls, "onMirrorVideoFrame", "([BZ)V");
            onMirrorStopMethod_ = env->GetMethodID(cls, "onMirrorStop", "()V");
            onAudioStartMethod_ = env->GetMethodID(cls, "onAudioStart", "(I)V");
            onAudioFrameMethod_ = env->GetMethodID(cls, "onAudioFrame", "([B)V");
            onAudioVolumeMethod_ = env->GetMethodID(cls, "onAudioVolume", "(D)V");
            onAudioStopMethod_ = env->GetMethodID(cls, "onAudioStop", "()V");
            env->DeleteLocalRef(cls);
        }
    }

    ~JniAirPlayListener() override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (getEnv(&env, attached) && callbackRef_) {
            env->DeleteGlobalRef(callbackRef_);
            callbackRef_ = nullptr;
            if (attached) vm_->DetachCurrentThread();
        }
    }

    void onPlayMedia(const std::string& url, double startPositionSeconds) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onPlayMediaMethod_) return;
        jstring jUrl = env->NewStringUTF(url.c_str());
        env->CallVoidMethod(callbackRef_, onPlayMediaMethod_, jUrl, startPositionSeconds);
        env->DeleteLocalRef(jUrl);
        if (attached) vm_->DetachCurrentThread();
    }

    void onShowPhoto(const std::vector<uint8_t>& imageBytes) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onShowPhotoMethod_) return;
        jbyteArray arr = env->NewByteArray(static_cast<jsize>(imageBytes.size()));
        env->SetByteArrayRegion(
            arr, 0, static_cast<jsize>(imageBytes.size()),
            reinterpret_cast<const jbyte*>(imageBytes.data())
        );
        env->CallVoidMethod(callbackRef_, onShowPhotoMethod_, arr);
        env->DeleteLocalRef(arr);
        if (attached) vm_->DetachCurrentThread();
    }

    void onSetRate(double rate) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onSetRateMethod_) return;
        env->CallVoidMethod(callbackRef_, onSetRateMethod_, rate);
        if (attached) vm_->DetachCurrentThread();
    }

    void onSeek(double positionSeconds) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onSeekMethod_) return;
        env->CallVoidMethod(callbackRef_, onSeekMethod_, positionSeconds);
        if (attached) vm_->DetachCurrentThread();
    }

    void onStop() override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onStopMethod_) return;
        env->CallVoidMethod(callbackRef_, onStopMethod_);
        if (attached) vm_->DetachCurrentThread();
    }

    void onMirrorStart(int width, int height) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onMirrorStartMethod_) return;
        env->CallVoidMethod(callbackRef_, onMirrorStartMethod_, width, height);
        if (attached) vm_->DetachCurrentThread();
    }

    void onMirrorVideoFrame(const std::vector<uint8_t>& annexBBytes, bool isConfig) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onMirrorVideoFrameMethod_) return;
        jbyteArray arr = env->NewByteArray(static_cast<jsize>(annexBBytes.size()));
        env->SetByteArrayRegion(
            arr, 0, static_cast<jsize>(annexBBytes.size()),
            reinterpret_cast<const jbyte*>(annexBBytes.data())
        );
        env->CallVoidMethod(
            callbackRef_, onMirrorVideoFrameMethod_, arr, isConfig ? JNI_TRUE : JNI_FALSE
        );
        env->DeleteLocalRef(arr);
        if (attached) vm_->DetachCurrentThread();
    }

    void onMirrorStop() override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onMirrorStopMethod_) return;
        env->CallVoidMethod(callbackRef_, onMirrorStopMethod_);
        if (attached) vm_->DetachCurrentThread();
    }

    void onAudioStart(int compressionType) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onAudioStartMethod_) return;
        env->CallVoidMethod(callbackRef_, onAudioStartMethod_, compressionType);
        if (attached) vm_->DetachCurrentThread();
    }

    void onAudioFrame(const std::vector<uint8_t>& frameBytes) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onAudioFrameMethod_) return;
        jbyteArray arr = env->NewByteArray(static_cast<jsize>(frameBytes.size()));
        env->SetByteArrayRegion(
            arr, 0, static_cast<jsize>(frameBytes.size()),
            reinterpret_cast<const jbyte*>(frameBytes.data())
        );
        env->CallVoidMethod(callbackRef_, onAudioFrameMethod_, arr);
        env->DeleteLocalRef(arr);
        if (attached) vm_->DetachCurrentThread();
    }

    void onAudioVolume(double linearGain) override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onAudioVolumeMethod_) return;
        env->CallVoidMethod(callbackRef_, onAudioVolumeMethod_, linearGain);
        if (attached) vm_->DetachCurrentThread();
    }

    void onAudioStop() override {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (!getEnv(&env, attached) || !onAudioStopMethod_) return;
        env->CallVoidMethod(callbackRef_, onAudioStopMethod_);
        if (attached) vm_->DetachCurrentThread();
    }

private:
    bool getEnv(JNIEnv** env, bool& attached) {
        attached = false;
        jint res = vm_->GetEnv(reinterpret_cast<void**>(env), JNI_VERSION_1_6);
        if (res == JNI_EDETACHED) {
            if (vm_->AttachCurrentThread(env, nullptr) != JNI_OK) return false;
            attached = true;
            return true;
        }
        return res == JNI_OK;
    }

    JavaVM* vm_;
    jobject callbackRef_;
    jmethodID onPlayMediaMethod_{nullptr};
    jmethodID onShowPhotoMethod_{nullptr};
    jmethodID onSetRateMethod_{nullptr};
    jmethodID onSeekMethod_{nullptr};
    jmethodID onStopMethod_{nullptr};
    jmethodID onMirrorStartMethod_{nullptr};
    jmethodID onMirrorVideoFrameMethod_{nullptr};
    jmethodID onMirrorStopMethod_{nullptr};
    jmethodID onAudioStartMethod_{nullptr};
    jmethodID onAudioFrameMethod_{nullptr};
    jmethodID onAudioVolumeMethod_{nullptr};
    jmethodID onAudioStopMethod_{nullptr};
};

struct NativeServerHandle {
    std::unique_ptr<JniAirPlayListener> listener;
    std::unique_ptr<AirPlayServer> server;
};

std::string jstringToStdString(JNIEnv* env, jstring s, const char* fallback) {
    if (!s) return fallback;
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : fallback);
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_aircast_firetv_airplay_AirPlayManager_nativeStartServer(
    JNIEnv* env,
    jobject /* thiz */,
    jstring deviceName,
    jstring deviceId,
    jstring piUuid,
    jint port,
    jobject callback
) {
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK) return 0;

    std::string name = jstringToStdString(env, deviceName, "AirCast-FireTV");
    std::string mac = jstringToStdString(env, deviceId, "58:55:CA:1A:E2:88");
    std::string pi = jstringToStdString(env, piUuid, "2e388006-13ba-4041-9a67-25dd4a43d536");

    jobject globalCallback = env->NewGlobalRef(callback);
    auto* handle = new NativeServerHandle();
    handle->listener = std::make_unique<JniAirPlayListener>(vm, globalCallback);
    handle->server = std::make_unique<AirPlayServer>(name, mac, pi, port, handle->listener.get());

    if (!handle->server->start()) {
        delete handle;
        return 0;
    }

    return reinterpret_cast<jlong>(handle);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aircast_firetv_airplay_AirPlayManager_nativeGetPublicKeyHex(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handlePtr
) {
    auto* handle = reinterpret_cast<NativeServerHandle*>(handlePtr);
    if (!handle || !handle->server) return env->NewStringUTF("");
    return env->NewStringUTF(handle->server->getPublicKeyHex().c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_aircast_firetv_airplay_AirPlayManager_nativeStopServer(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handlePtr
) {
    auto* handle = reinterpret_cast<NativeServerHandle*>(handlePtr);
    if (!handle) return;
    if (handle->server) handle->server->stop();
    delete handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_aircast_firetv_airplay_AirPlayManager_nativeUpdatePlaybackState(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handlePtr,
    jdouble positionSeconds,
    jdouble durationSeconds,
    jboolean isPlaying
) {
    auto* handle = reinterpret_cast<NativeServerHandle*>(handlePtr);
    if (!handle || !handle->server) return;
    handle->server->updatePlaybackState(positionSeconds, durationSeconds, isPlaying == JNI_TRUE);
}
