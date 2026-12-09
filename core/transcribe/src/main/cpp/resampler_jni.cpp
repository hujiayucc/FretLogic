#include <jni.h>
#include <cmath>
#include <cstdint>
#include <vector>
#include "speex_resampler.h"

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_hujiayucc_fretlogic_core_transcribe_decode_SpeexResampler_nativeCreate(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint inRate,
    jint outRate,
    jint quality
) {
    if (inRate <= 0 || outRate <= 0) {
        return 0L;
    }
    int err = RESAMPLER_ERR_SUCCESS;
    SpeexResamplerState* state = speex_resampler_init(
        1, // Mono
        static_cast<spx_uint32_t>(inRate),
        static_cast<spx_uint32_t>(outRate),
        static_cast<int>(quality),
        &err
    );
    if (err != RESAMPLER_ERR_SUCCESS || state == nullptr) {
        return 0L;
    }
    speex_resampler_skip_zeros(state);
    return reinterpret_cast<jlong>(state);
}

JNIEXPORT jint JNICALL
Java_com_hujiayucc_fretlogic_core_transcribe_decode_SpeexResampler_nativeGetInputLatency(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* state = reinterpret_cast<SpeexResamplerState*>(handle);
    if (state == nullptr) {
        return 0;
    }
    return static_cast<jint>(speex_resampler_get_input_latency(state));
}

JNIEXPORT jfloatArray JNICALL
Java_com_hujiayucc_fretlogic_core_transcribe_decode_SpeexResampler_nativeProcess(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray input,
    jint inputLen,
    jint inRate,
    jint outRate
) {
    auto* state = reinterpret_cast<SpeexResamplerState*>(handle);
    if (state == nullptr || input == nullptr || inputLen <= 0 || inRate <= 0 || outRate <= 0) {
        return env->NewFloatArray(0);
    }
    jsize arrayLen = env->GetArrayLength(input);
    if (inputLen > arrayLen) {
        return env->NewFloatArray(0);
    }

    jfloat* inPtr = env->GetFloatArrayElements(input, nullptr);
    if (inPtr == nullptr) {
        return env->NewFloatArray(0);
    }

    spx_uint32_t inLen = static_cast<spx_uint32_t>(inputLen);
    spx_uint32_t outCap = static_cast<spx_uint32_t>(
        std::ceil(static_cast<double>(inputLen) * static_cast<double>(outRate) / static_cast<double>(inRate))
    ) + 64;

    std::vector<float> outBuf(outCap);
    spx_uint32_t outLen = outCap;

    int err = speex_resampler_process_float(state, 0, inPtr, &inLen, outBuf.data(), &outLen);
    env->ReleaseFloatArrayElements(input, inPtr, JNI_ABORT);

    if (err != RESAMPLER_ERR_SUCCESS) {
        return env->NewFloatArray(0);
    }

    jfloatArray result = env->NewFloatArray(static_cast<jsize>(outLen));
    if (result != nullptr && outLen > 0) {
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(outLen), outBuf.data());
    }
    return result;
}

JNIEXPORT void JNICALL
Java_com_hujiayucc_fretlogic_core_transcribe_decode_SpeexResampler_nativeDestroy(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto* state = reinterpret_cast<SpeexResamplerState*>(handle);
    if (state != nullptr) {
        speex_resampler_destroy(state);
    }
}

} // extern "C"
