cmake_minimum_required(VERSION 3.22.1)
project(fretlogic_hifi LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
add_link_options("-Wl,-z,max-page-size=16384")

# Unmodified release archives. Extract into the per-ABI build tree, never into sources.
function(unpack archive hash)
    set(path "${CMAKE_CURRENT_SOURCE_DIR}/third_party/${archive}")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${path}")
    file(SHA256 "${path}" actual)
    if(NOT actual STREQUAL hash)
        message(FATAL_ERROR "Source checksum mismatch: ${archive}")
    endif()
    if(NOT EXISTS "${CMAKE_CURRENT_BINARY_DIR}/${hash}.stamp")
        file(ARCHIVE_EXTRACT INPUT "${path}" DESTINATION "${CMAKE_CURRENT_BINARY_DIR}")
        file(TOUCH "${CMAKE_CURRENT_BINARY_DIR}/${hash}.stamp")
    endif()
endfunction()
unpack(libusb.tar.bz2 fea36f34f9156400209595e300840767ab1a385ede1dc7ee893015aea9c6dbaf)
unpack(flac.tar.xz f2c1c76592a82ffff8413ba3c4a1299b6c7ab06c734dee03fd88630485c2b920)

set(usb "${CMAKE_CURRENT_BINARY_DIR}/libusb-${USB_VERSION}/libusb")
set(sources core.c descriptor.c hotplug.c io.c sync.c strerror.c os/linux_usbfs.c
    os/events_posix.c os/threads_posix.c os/linux_netlink.c)
list(TRANSFORM sources PREPEND "${usb}/")
add_library(fretlogic_usb SHARED ${sources})
target_include_directories(fretlogic_usb PUBLIC "${usb}" PRIVATE "${usb}/../android" "${usb}/os")
target_compile_options(fretlogic_usb PRIVATE -fvisibility=hidden)
target_link_libraries(fretlogic_usb PRIVATE log)

set(flac "${CMAKE_CURRENT_BINARY_DIR}/flac-${FLAC_VERSION}")
set(decoder bitmath.c bitreader.c cpu.c crc.c fixed.c float.c format.c lpc.c md5.c
    memory.c metadata_object.c stream_decoder.c)
list(TRANSFORM decoder PREPEND "${flac}/src/libFLAC/")
add_library(flac_decoder STATIC ${decoder})
target_include_directories(flac_decoder PUBLIC "${flac}/include" PRIVATE "${flac}/src/libFLAC/include")
target_compile_definitions(flac_decoder PRIVATE FLAC__NO_ASM FLAC__NO_DLL FLAC__HAS_OGG=0
    HAVE_LROUND=1 HAVE_STDINT_H=1 HAVE_INTTYPES_H=1 HAVE_BYTESWAP_H=1
    PACKAGE_VERSION="${FLAC_VERSION}")
target_compile_options(flac_decoder PRIVATE -O3)

add_library(fretlogic_hifi SHARED usb_stream.cpp flac_reader.cpp)
target_link_libraries(fretlogic_hifi PRIVATE fretlogic_usb flac_decoder m)
