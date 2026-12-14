#include <jni.h>
#include <libusb.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>
#include <cmath>

namespace {
using namespace std::chrono_literals;

// The Android connection owns the authorized fd and the interface claim. Only the
// event thread submits, cancels and recycles transfers. The producer owns close().
struct Stream {
    libusb_context *context = nullptr;
    libusb_device_handle *device = nullptr;
    struct Slot {
        libusb_transfer *transfer = nullptr;
        std::vector<unsigned char> data;
        bool pending = false;
        int frames = 0;
        ~Slot() { if (transfer) libusb_free_transfer(transfer); }
    };
    Slot out[6], feedback;
    std::thread worker;
    std::mutex mutex;
    std::condition_variable available;
    std::vector<unsigned char> ring;
    size_t head = 0, size = 0;
    int packet = 0, hz = 0, bytes = 0, busHz = 0;
    double nominal = 0, perPacket = 0, fraction = 0;
    int pending = 0;
    std::atomic<bool> stopping{false}, failed{false}, draining{false}, done{false};
    std::atomic<int64_t> played{0};
    int64_t written = 0;

    ~Stream() {
        stopping = true;
        if (worker.joinable()) worker.join();
        if (device) libusb_close(device);
        if (context) libusb_exit(context);
    }

    bool init(Slot &slot, int ep, int length, int packets) {
        slot.transfer = libusb_alloc_transfer(packets);
        if (!slot.transfer) return false;
        slot.data.resize(packets * length);
        libusb_fill_iso_transfer(slot.transfer, device, ep, slot.data.data(), slot.data.size(),
            packets, completed, this, 1000);
        libusb_set_iso_packet_lengths(slot.transfer, length);
        return true;
    }

    void submit(Slot &slot) {
        if (failed || stopping) return;
        if (&slot != &feedback) {
            std::unique_lock<std::mutex> guard(mutex);
            if (draining && size == 0) return;
            int total = 0;
            auto t = slot.transfer;
            for (int i = 0; i < t->num_iso_packets; ++i) {
                fraction += perPacket;
                int frames = int(fraction + 1e-9);
                fraction -= frames;
                int count = frames * bytes;
                if (count > packet || (size < size_t(count) && !draining)) {
                    // Never pad DSD with PCM zeros or drop a partial frame.
                    failed = true;
                    return;
                }
                count = std::min<int>(count, size);
                t->iso_packet_desc[i].length = count;
                size_t first = std::min<size_t>(count, ring.size() - head);
                memcpy(t->buffer + total, ring.data() + head, first);
                memcpy(t->buffer + total + first, ring.data(), count - first);
                head = (head + count) % ring.size();
                total += count;
                size -= count;
            }
            t->length = total;
            slot.frames = total / bytes;
            available.notify_all();
        }
        if (libusb_submit_transfer(slot.transfer) != 0) failed = true;
        else { slot.pending = true; ++pending; }
    }

    static void LIBUSB_CALL completed(libusb_transfer *t) {
        auto &s = *static_cast<Stream *>(t->user_data);
        auto slot = &s.feedback;
        for (auto &item : s.out) if (item.transfer == t) slot = &item;
        slot->pending = false;
        --s.pending;
        if (s.stopping || s.failed) return;
        if (t->status != LIBUSB_TRANSFER_COMPLETED) { s.failed = true; return; }
        for (int i = 0; i < t->num_iso_packets; ++i) {
            if (t->iso_packet_desc[i].status != LIBUSB_TRANSFER_COMPLETED) { s.failed = true; return; }
        }
        if (slot == &s.feedback) {
            const auto n = t->iso_packet_desc[0].actual_length;
            if (n == 3 || n == 4) {
                unsigned raw = 0;
                for (unsigned i = 0; i < n; ++i) raw |= unsigned(t->buffer[i]) << (8 * i);
                const double measured = raw / (n == 3 ? 16384.0 : 65536.0) * s.busHz / s.hz;
                if (std::abs(measured - s.nominal) < s.nominal * 0.02)
                    s.perPacket += (measured - s.perPacket) / 8;
                else if (raw) s.failed = true;
            }
        } else {
            s.played += slot->frames;
        }
        s.submit(*slot);
    }

    void run() {
        if (feedback.transfer) submit(feedback);
        for (auto &item : out) submit(item);
        bool cancelled = false;
        while (pending) {
            if (draining && played.load() == written) stopping = true;
            if ((failed || stopping) && !cancelled) {
                for (auto &item : out) if (item.pending) libusb_cancel_transfer(item.transfer);
                if (feedback.pending) libusb_cancel_transfer(feedback.transfer);
                cancelled = true;
            }
            timeval wait{0, 10000};
            int error = libusb_handle_events_timeout(context, &wait);
            if (error < 0 && error != LIBUSB_ERROR_INTERRUPTED) failed = true;
        }
        done = true;
        available.notify_all();
    }
};
}

#define EXPORT extern "C" JNIEXPORT
#define METHOD(name) JNICALL Java_com_hujiayucc_fretlogic_core_audio_hifi_NativeAudio_##name

EXPORT jint METHOD(speed)(JNIEnv *, jobject, jint fd) {
    return ioctl(fd, USBDEVFS_GET_SPEED);
}

EXPORT jlong METHOD(open)(JNIEnv *, jobject, jint fd, jint ep, jint feedback, jint packet,
        jint hz, jint rate, jint bytes, jint capacity, jboolean highSpeed) {
    if (fd < 0 || hz < 125 || hz > 8000 || rate < 8000 || rate > 768000 ||
        bytes < 4 || bytes > 8 || packet <= 0 || packet > 3072 || capacity <= 0 || capacity > 1000000)
        return 0;
    auto s = std::make_unique<Stream>();
    libusb_init_option option{};
    option.option = LIBUSB_OPTION_NO_DEVICE_DISCOVERY;
    if (libusb_init_context(&s->context, &option, 1) < 0 ||
        libusb_wrap_sys_device(s->context, fd, &s->device) != 0) return 0;
    s->ring.resize(capacity * bytes);
    s->bytes = bytes;
    s->packet = packet;
    s->hz = hz;
    s->busHz = highSpeed ? 8000 : 1000;
    s->nominal = s->perPacket = double(rate) / hz;
    for (auto &item : s->out)
        if (!s->init(item, ep, packet, std::max(1, hz / 500))) return 0;
    if (feedback && !s->init(s->feedback, feedback, highSpeed ? 4 : 3, 1)) return 0;
    return reinterpret_cast<jlong>(s.release());
}

EXPORT jboolean METHOD(write)(JNIEnv *env, jobject, jlong handle, jbyteArray data, jint count) {
    auto &s = *reinterpret_cast<Stream *>(handle);
    if (count <= 0 || count > env->GetArrayLength(data) || count % s.bytes || size_t(count) > s.ring.size())
        return false;
    std::unique_lock<std::mutex> lock(s.mutex);
    if (!s.available.wait_for(lock, 200ms, [&]{ return s.size + count <= s.ring.size() || s.failed; })
        || s.failed || s.done) return false;
    size_t tail = (s.head + s.size) % s.ring.size();
    int first = std::min<size_t>(count, s.ring.size() - tail);
    env->GetByteArrayRegion(data, 0, first, reinterpret_cast<jbyte *>(s.ring.data() + tail));
    env->GetByteArrayRegion(data, first, count - first, reinterpret_cast<jbyte *>(s.ring.data()));
    s.size += count;
    s.written += count / s.bytes;
    return true;
}

EXPORT jboolean METHOD(start)(JNIEnv *, jobject, jlong handle) {
    auto &s = *reinterpret_cast<Stream *>(handle);
    if (s.worker.joinable() || s.failed) return false;
    s.worker = std::thread([&s]{ s.run(); });
    return true;
}

EXPORT jlong METHOD(played)(JNIEnv *, jobject, jlong handle) {
    auto &s = *reinterpret_cast<Stream *>(handle);
    return s.failed ? -1 : s.played.load();
}

EXPORT jboolean METHOD(finish)(JNIEnv *, jobject, jlong handle) {
    auto &s = *reinterpret_cast<Stream *>(handle);
    s.draining = true;
    if (!s.worker.joinable()) s.worker = std::thread([&s]{ s.run(); });
    std::unique_lock<std::mutex> lock(s.mutex);
    return s.available.wait_for(lock, 2s, [&]{ return s.done.load(); }) &&
        !s.failed && s.written == s.played.load();
}

EXPORT void METHOD(close)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Stream *>(handle);
}
