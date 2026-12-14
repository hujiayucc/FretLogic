#include <jni.h>
#include <FLAC/stream_decoder.h>
#include <algorithm>
#include <vector>

namespace {
struct Reader {
    JNIEnv *env;
    jobject receiver;
    jmethodID read, samples;
    jbyteArray input, output;
    std::vector<jbyte> pcm;
    bool failed = false;
    uint64_t frames = 0, expected = 0;
    unsigned rate = 0, bits = 0;
};

FLAC__StreamDecoderReadStatus readBytes(const FLAC__StreamDecoder *, FLAC__byte *data,
                                       size_t *count, void *opaque) {
    auto &r = *static_cast<Reader *>(opaque);
    if (r.failed || r.env->ExceptionCheck()) return FLAC__STREAM_DECODER_READ_STATUS_ABORT;
    auto n = r.env->CallIntMethod(r.receiver, r.read, r.input, int(std::min<size_t>(*count, 32768)));
    if (r.env->ExceptionCheck() || n == 0) return FLAC__STREAM_DECODER_READ_STATUS_ABORT;
    if (n < 0) {
        *count = 0;
        return FLAC__STREAM_DECODER_READ_STATUS_END_OF_STREAM;
    }
    *count = n;
    r.env->GetByteArrayRegion(r.input, 0, n, reinterpret_cast<jbyte *>(data));
    return FLAC__STREAM_DECODER_READ_STATUS_CONTINUE;
}

void metadata(const FLAC__StreamDecoder *, const FLAC__StreamMetadata *m, void *opaque) {
    if (m->type != FLAC__METADATA_TYPE_STREAMINFO) return;
    auto &r = *static_cast<Reader *>(opaque);
    const auto &info = m->data.stream_info;
    r.expected = info.total_samples;
    r.bits = info.bits_per_sample;
    r.rate = info.sample_rate;
    if (info.channels != 2 || (r.bits != 16 && r.bits != 24 && r.bits != 32)) r.failed = true;
}

FLAC__StreamDecoderWriteStatus samples(const FLAC__StreamDecoder *, const FLAC__Frame *frame,
                                      const FLAC__int32 *const channels[], void *opaque) {
    auto &r = *static_cast<Reader *>(opaque);
    const auto &h = frame->header;
    if (r.failed || h.channels != 2 || !r.rate || h.sample_rate != r.rate ||
        h.bits_per_sample != r.bits || h.blocksize > 65535 || r.env->ExceptionCheck())
        return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT;
    int n = 0;
    for (unsigned i = 0; i < h.blocksize; ++i)
        for (int c = 0; c < 2; ++c)
            for (unsigned shift = 0; shift < r.bits; shift += 8)
                r.pcm[n++] = static_cast<jbyte>(uint32_t(channels[c][i]) >> shift);
    r.env->SetByteArrayRegion(r.output, 0, n, r.pcm.data());
    r.env->CallVoidMethod(r.receiver, r.samples, jint(r.rate), jint(r.bits), r.output, n);
    r.frames += h.blocksize;
    return r.env->ExceptionCheck() ? FLAC__STREAM_DECODER_WRITE_STATUS_ABORT :
        FLAC__STREAM_DECODER_WRITE_STATUS_CONTINUE;
}

void error(const FLAC__StreamDecoder *, FLAC__StreamDecoderErrorStatus, void *opaque) {
    static_cast<Reader *>(opaque)->failed = true;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hujiayucc_fretlogic_core_audio_hifi_NativeAudio_decode(JNIEnv *env, jobject, jobject reader) {
    const auto cls = env->GetObjectClass(reader);
    Reader r{env, reader, env->GetMethodID(cls, "read", "([BI)I"),
             env->GetMethodID(cls, "samples", "(II[BI)V"),
             env->NewByteArray(32768), env->NewByteArray(65536 * 8), std::vector<jbyte>(65536 * 8)};
    if (env->ExceptionCheck()) return false;
    auto decoder = FLAC__stream_decoder_new();
    if (!decoder) return false;
    FLAC__stream_decoder_set_md5_checking(decoder, true);
    bool ok = FLAC__stream_decoder_init_stream(decoder, readBytes, nullptr, nullptr, nullptr, nullptr,
        samples, metadata, error, &r) == FLAC__STREAM_DECODER_INIT_STATUS_OK;
    ok = ok && FLAC__stream_decoder_process_until_end_of_stream(decoder);
    ok = FLAC__stream_decoder_finish(decoder) && ok;
    FLAC__stream_decoder_delete(decoder);
    return ok && !r.failed && r.frames && (!r.expected || r.frames == r.expected);
}
