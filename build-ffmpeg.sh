#!/bin/bash
# Compiles FFmpeg with x264 for 64-bit Android phones, into build/ffmpeg/libffmpeg.so.
# Runs on 64-bit Linux and downloads the Android NDK (a few GB once unpacked).
set -euo pipefail
cd "$(dirname "$0")"; mkdir -p build/ffmpeg; cd build/ffmpeg
X264=31e19f92f00c7003fa115047ce50978bc98c3a0d
FFMPEG=n8.0
NDK=android-ndk-r27c

[ -d $NDK ] || { curl -fL https://dl.google.com/android/repository/$NDK-linux.zip -o ndk.zip; unzip -q ndk.zip; rm ndk.zip; }
[ -d x264-$X264 ] || curl -fL https://codeload.github.com/mirror/x264/tar.gz/$X264 | tar xz
[ -d FFmpeg-$FFMPEG ] || curl -fL https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/refs/tags/$FFMPEG | tar xz

T=$PWD/$NDK/toolchains/llvm/prebuilt/linux-x86_64; P=$PWD/out
export PATH=$T/bin:$PATH CC=aarch64-linux-android29-clang

(cd x264-$X264
./configure --host=aarch64-linux-android --cross-prefix=llvm- --sysroot=$T/sysroot \
  --enable-static --enable-pic --disable-cli --disable-opencl --prefix=$P
make -j"$(nproc)"; make install)

(cd FFmpeg-$FFMPEG
PKG_CONFIG_LIBDIR=$P/lib/pkgconfig ./configure --target-os=android --arch=aarch64 --enable-cross-compile \
  --cc=$CC --nm=llvm-nm --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip \
  --pkg-config=pkg-config --pkg-config-flags=--static --sysroot=$T/sysroot --enable-pic \
  --enable-gpl --enable-libx264 --disable-doc --disable-debug --disable-network --disable-autodetect --enable-zlib \
  --disable-ffplay --disable-ffprobe --disable-avdevice --disable-everything \
  --enable-protocol=file,pipe --enable-demuxer=mov,matroska,mpegts,avi --enable-muxer=mp4 --enable-encoder=libx264,aac \
  --enable-decoder=h264,hevc,vp8,vp9,mpeg4,h263,mjpeg,aac,aac_latm,mp3,opus,vorbis,flac,amrnb,amrwb,ac3,eac3,pcm_s16le,pcm_s16be,pcm_s24le \
  --enable-parser=h264,hevc,vp8,vp9,mpeg4video,h263,aac,aac_latm,mpegaudio,opus,vorbis,flac,ac3 \
  --enable-bsf=extract_extradata,aac_adtstoasc --enable-filter=scale,format,aresample,aformat,null,anull,transpose,hflip,vflip \
  --extra-cflags="-I$P/include" --extra-ldflags="-L$P/lib -Wl,-z,max-page-size=16384"
make -j"$(nproc)" ffmpeg; llvm-strip -o ../libffmpeg.so ffmpeg)
ls -l libffmpeg.so
