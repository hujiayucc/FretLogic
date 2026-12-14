// Replace only submission. Exercise the actual packetizer and completion callback
// against allocated libusb transfers, without opening any device.
#include <libusb.h>
#include <cassert>
#include <iostream>
static int fakeSubmit(libusb_transfer *) { return 0; }
#define libusb_submit_transfer fakeSubmit
#include "../../main/cpp/usb_stream.cpp"
#undef libusb_submit_transfer

static void testPackets(int rate, int hz, int width) {
    Stream s;
    s.hz = s.busHz = hz;
    s.packet = 1024;
    s.bytes = width;
    s.nominal = s.perPacket = double(rate) / hz;
    s.size = rate * width;
    s.ring.resize(s.size);
    s.head = s.size - 11;
    for (size_t i = 0; i < s.size; ++i) s.ring[(s.head + i) % s.size] = i & 255;
    s.draining = true;
    auto &slot = s.out[0];
    assert(s.init(slot, 1, s.packet, hz / 500));
    s.submit(slot);
    size_t i = 0;
    while (slot.pending) {
        auto t = slot.transfer;
        for (int n = 0; n < t->num_iso_packets; ++n) {
            auto length = t->iso_packet_desc[n].length;
            assert(length % width == 0 && length <= unsigned(s.packet));
        }
        for (int j = 0; j < t->length; ++j) assert(t->buffer[j] == (i++ & 255));
        Stream::completed(t);
    }
    assert(!s.failed && s.played == rate && i == size_t(rate * width));
}

static void testFeedback(int bus, unsigned raw, int length) {
    Stream s;
    s.nominal = s.perPacket = 48000.0 / bus;
    s.busHz = s.hz = bus;
    assert(s.init(s.feedback, 0x81, length, 1));
    s.submit(s.feedback);
    auto t = s.feedback.transfer;
    t->iso_packet_desc[0].actual_length = length;
    for (int i = 0; i < length; ++i) t->buffer[i] = raw >> (8 * i);
    Stream::completed(t);
    assert(!s.failed && s.perPacket > s.nominal && s.perPacket < s.nominal * 1.01);
    memset(t->buffer, 255, length);
    Stream::completed(t);
    assert(s.failed);
}

int main() {
    testPackets(44100, 1000, 4);
    testPackets(192000, 8000, 6);
    testPackets(384000, 8000, 8);
    testPackets(705600, 8000, 8);
    testPackets(768000, 8000, 8);
    testFeedback(1000, (48 << 14) + 100, 3);
    testFeedback(8000, (6 << 16) + 100, 4);
    Stream s;
    s.packet = 192;
    s.bytes = 4;
    s.perPacket = 48;
    s.ring.resize(192);
    assert(s.init(s.out[0], 1, s.packet, 1));
    s.submit(s.out[0]);
    assert(s.failed && !s.out[0].pending);
    std::cout << "USB packets, wrap, feedback and starvation passed\n";
}
