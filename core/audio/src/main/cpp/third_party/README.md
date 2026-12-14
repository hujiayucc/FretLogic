Unmodified upstream source releases for offline Android builds. Versions are pinned in
`gradle/libs.versions.toml`. CMake verifies SHA-256 before extraction.

* [libusb](https://github.com/libusb/libusb/releases/download/v1.0.30/libusb-1.0.30.tar.bz2) is dynamically linked as libfretlogic_usb.so (LGPL-2.1 or later). Replace the archive with a compatible source release, update the checksum and version, and run `./gradlew :app:assembleDebug` to rebuild with a modified library.
* [FLAC](https://downloads.xiph.org/releases/flac/flac-1.5.0.tar.xz) supplies the BSD-licensed libFLAC decoder only.

License texts are included in the APK under assets/licenses.
