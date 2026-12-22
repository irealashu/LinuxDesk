#!/usr/bin/env bash
# ==============================================================================
# LinuxDesk Native Binary Cross-Compilation Pipeline (Android NDK, 16 KB Aligned)
# Builds:
#   - libtalloc.so       (Samba talloc 2.4.2)
#   - libproot.so        (Termux proot fork pinned at v5.1.107-66+, glibc 2.41+ safe)
#   - libproot-loader.so (PRoot ELF loader binary)
#   - libbusybox.so      (Static BusyBox 1.36.1)
#
# Target Hardware: Realme GT 7 (MediaTek Dimensity 9400e, arm64-v8a, Android 17)
# Optional CI ABI: x86_64 (pass --with-x86_64)
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
BUILD_ROOT="${PROJECT_ROOT}/build/native-src"
JNILIBS_DIR="${PROJECT_ROOT}/app/src/main/jniLibs"

# Pinned upstream revisions (Termux proot >= 5.1.107-66 fixes glibc 2.41+ rseq/clone3 hangs)
PROOT_REPO="https://github.com/termux/proot.git"
PROOT_COMMIT="980268a4b25711c48664684031b89401f732234e" # Termux proot v5.1.107-66+
TALLOC_VERSION="2.4.2"
TALLOC_URL="https://www.samba.org/ftp/talloc/talloc-${TALLOC_VERSION}.tar.gz"
TALLOC_SHA256="85ecf9e465e20f98f9950a52e9a411e14320bc555fa257d87697b7e7a9b1d8a6"
BUSYBOX_VERSION="1.36.1"
BUSYBOX_URL="https://busybox.net/downloads/busybox-${BUSYBOX_VERSION}.tar.bz2"
BUSYBOX_SHA256="b8cc24c9574d809e7279c3be349795c5d5ceb6fdf19ca709f80090e79e30d895"

MIN_API=26
BUILD_ABIS=("arm64-v8a")

for arg in "$@"; do
    case "$arg" in
        --with-x86_64)
            BUILD_ABIS+=("x86_64")
            ;;
        --clean)
            rm -rf "${BUILD_ROOT}"
            ;;
        --help|-h)
            echo "Usage: $0 [--with-x86_64] [--clean]"
            echo "Requires ANDROID_NDK_HOME (or ANDROID_SDK_ROOT/ndk/<version>) on PATH."
            exit 0
            ;;
        *)
            echo "Unknown option: $arg" >&2
            exit 1
            ;;
    esac
done

detect_ndk() {
    if [[ -n "${ANDROID_NDK_HOME:-}" && -d "${ANDROID_NDK_HOME}" ]]; then
        echo "${ANDROID_NDK_HOME}"
        return
    fi
    if [[ -n "${ANDROID_NDK_ROOT:-}" && -d "${ANDROID_NDK_ROOT}" ]]; then
        echo "${ANDROID_NDK_ROOT}"
        return
    fi
    local sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
    if [[ -n "${sdk}" && -d "${sdk}/ndk" ]]; then
        local latest
        latest="$(find "${sdk}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
        if [[ -n "${latest}" ]]; then
            echo "${latest}"
            return
        fi
    fi
    echo "ERROR: Android NDK not found. Export ANDROID_NDK_HOME=/path/to/android-ndk-r27c" >&2
    exit 1
}

NDK_DIR="$(detect_ndk)"
HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
HOST_ARCH="$(uname -m)"
HOST_TAG="${HOST_OS}-${HOST_ARCH}"
TOOLCHAIN="${NDK_DIR}/toolchains/llvm/prebuilt/${HOST_TAG}"
if [[ ! -d "${TOOLCHAIN}" ]]; then
    TOOLCHAIN="${NDK_DIR}/toolchains/llvm/prebuilt/${HOST_OS}-x86_64"
fi
if [[ ! -d "${TOOLCHAIN}" ]]; then
    echo "ERROR: NDK LLVM toolchain not found at ${TOOLCHAIN}" >&2
    exit 1
fi

LLVM_AR="${TOOLCHAIN}/bin/llvm-ar"
LLVM_STRIP="${TOOLCHAIN}/bin/llvm-strip"
LLVM_READELF="${TOOLCHAIN}/bin/llvm-readelf"
PAGE_ALIGN_LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"

mkdir -p "${BUILD_ROOT}/downloads"

download_and_verify() {
    local url="$1"
    local dest="$2"
    local expected_sha="$3"
    if [[ ! -f "${dest}" ]]; then
        echo "[download] ${url}"
        curl -fL --retry 3 --proto '=https' --tlsv1.2 "${url}" -o "${dest}.tmp"
        mv "${dest}.tmp" "${dest}"
    fi
    local actual_sha
    actual_sha="$(sha256sum "${dest}" | awk '{print $1}')"
    if [[ "${actual_sha}" != "${expected_sha}" ]]; then
        echo "ERROR: SHA-256 mismatch for ${dest}" >&2
        echo "  Expected: ${expected_sha}" >&2
        echo "  Actual:   ${actual_sha}" >&2
        rm -f "${dest}"
        exit 1
    fi
}

verify_16k_alignment() {
    local elf_file="$1"
    echo "[verify-16k] Checking ELF LOAD alignment for $(basename "${elf_file}")"
    local bad_align
    bad_align="$("${LLVM_READELF}" -lW "${elf_file}" | awk '$1 == "LOAD" { align = $NF; if (align != "0x4000" && align != "0x10000" && align != "0x200000") print align }')"
    if [[ -n "${bad_align}" ]]; then
        echo "ERROR: ${elf_file} has non-16KB-aligned LOAD segments: ${bad_align}" >&2
        exit 1
    fi
}

fetch_sources() {
    download_and_verify "${TALLOC_URL}" "${BUILD_ROOT}/downloads/talloc-${TALLOC_VERSION}.tar.gz" "${TALLOC_SHA256}"
    download_and_verify "${BUSYBOX_URL}" "${BUILD_ROOT}/downloads/busybox-${BUSYBOX_VERSION}.tar.bz2" "${BUSYBOX_SHA256}"

    if [[ ! -d "${BUILD_ROOT}/proot-src/.git" ]]; then
        echo "[git] Cloning Termux proot..."
        git clone --depth 50 "${PROOT_REPO}" "${BUILD_ROOT}/proot-src"
    fi
    (
        cd "${BUILD_ROOT}/proot-src"
        git fetch --depth 50 origin "${PROOT_COMMIT}" 2>/dev/null || git fetch --tags origin
        git checkout --force "${PROOT_COMMIT}" 2>/dev/null || git checkout --force master
    )
}

build_for_abi() {
    local abi="$1"
    local triple=""
    local proot_arch_flags=""
    case "${abi}" in
        arm64-v8a)
            triple="aarch64-linux-android"
            proot_arch_flags="-DARCH_ARM64"
            ;;
        x86_64)
            triple="x86_64-linux-android"
            proot_arch_flags="-DARCH_X86_64"
            ;;
        *)
            echo "ERROR: Unsupported ABI '${abi}' (only arm64-v8a and x86_64 are permitted)" >&2
            exit 1
            ;;
    esac

    local cc="${TOOLCHAIN}/bin/${triple}${MIN_API}-clang"
    local abi_build="${BUILD_ROOT}/${abi}"
    local stage_prefix="${abi_build}/stage"
    local out_dir="${JNILIBS_DIR}/${abi}"
    mkdir -p "${abi_build}" "${stage_prefix}/include" "${stage_prefix}/lib" "${out_dir}"

    echo "============================================================"
    echo "Building native LinuxDesk binaries for ${abi} (API ${MIN_API}, 16 KB aligned)"
    echo "Compiler: ${cc}"
    echo "============================================================"

    # 1. Build libtalloc.so (directly compiled as shared library with 16 KB page alignment)
    local talloc_dir="${abi_build}/talloc-${TALLOC_VERSION}"
    rm -rf "${talloc_dir}"
    tar -xzf "${BUILD_ROOT}/downloads/talloc-${TALLOC_VERSION}.tar.gz" -C "${abi_build}"
    cat > "${talloc_dir}/replace.h" <<'EOF'
#ifndef LINUXDESK_TALLOC_REPLACE_H
#define LINUXDESK_TALLOC_REPLACE_H
#include <errno.h>
#include <limits.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#ifndef MIN
#define MIN(a,b) ((a)<(b)?(a):(b))
#endif
#ifndef MAX
#define MAX(a,b) ((a)>(b)?(a):(b))
#endif
#ifndef discard_const_p
#define discard_const_p(type, ptr) ((type *)(uintptr_t)(ptr))
#endif
#ifndef _PUBLIC_
#define _PUBLIC_ __attribute__((visibility("default")))
#endif
#ifndef PRINTF_ATTRIBUTE
#define PRINTF_ATTRIBUTE(a1, a2) __attribute__((format(__printf__, a1, a2)))
#endif
#endif
EOF
    "${cc}" -O2 -fPIC -shared \
        -I"${talloc_dir}" \
        -D_GNU_SOURCE -DHAVE_STRNLEN=1 -DHAVE_VA_COPY=1 \
        -Wl,-soname,libtalloc.so ${PAGE_ALIGN_LDFLAGS} \
        "${talloc_dir}/talloc.c" \
        -o "${stage_prefix}/lib/libtalloc.so"
    cp "${talloc_dir}/talloc.h" "${stage_prefix}/include/"
    cp "${stage_prefix}/lib/libtalloc.so" "${out_dir}/libtalloc.so"
    "${LLVM_STRIP}" --strip-unneeded "${out_dir}/libtalloc.so"
    verify_16k_alignment "${out_dir}/libtalloc.so"

    # 2. Build Termux proot (libproot.so) + loader (libproot-loader.so)
    local proot_dir="${abi_build}/proot"
    rm -rf "${proot_dir}"
    cp -a "${BUILD_ROOT}/proot-src" "${proot_dir}"
    make -C "${proot_dir}/src" clean || true
    make -C "${proot_dir}/src" -j"$(nproc)" \
        CC="${cc}" \
        AR="${LLVM_AR}" \
        STRIP="${LLVM_STRIP}" \
        CFLAGS="-O2 -fPIE -I${stage_prefix}/include -DUSERLAND ${proot_arch_flags} -DPROOT_UNBUNDLE_LOADER='\"/data/local/tmp\"'" \
        LDFLAGS="-pie -L${stage_prefix}/lib -ltalloc -Wl,-rpath,\$ORIGIN ${PAGE_ALIGN_LDFLAGS}" \
        LOADER_CFLAGS="-fPIC -ffreestanding -O2" \
        LOADER_LDFLAGS="-static -nostdlib ${PAGE_ALIGN_LDFLAGS}" \
        proot loader

    cp "${proot_dir}/src/proot" "${out_dir}/libproot.so"
    cp "${proot_dir}/src/loader/loader" "${out_dir}/libproot-loader.so"
    cp "${proot_dir}/src/loader/loader" "${out_dir}/libloader.so"
    "${LLVM_STRIP}" --strip-all "${out_dir}/libproot.so"
    "${LLVM_STRIP}" --strip-all "${out_dir}/libproot-loader.so"
    "${LLVM_STRIP}" --strip-all "${out_dir}/libloader.so"
    verify_16k_alignment "${out_dir}/libproot.so"
    verify_16k_alignment "${out_dir}/libproot-loader.so"

    # 3. Build static BusyBox (libbusybox.so) for archive extraction & host shell fallback
    local bb_dir="${abi_build}/busybox-${BUSYBOX_VERSION}"
    rm -rf "${bb_dir}"
    tar -xjf "${BUILD_ROOT}/downloads/busybox-${BUSYBOX_VERSION}.tar.bz2" -C "${abi_build}"
    make -C "${bb_dir}" defconfig
    # Configure Android NDK compatible BusyBox (disable host-only kernel features)
    sed -i 's/^# CONFIG_STATIC is not set/CONFIG_STATIC=y/' "${bb_dir}/.config"
    sed -i 's/^CONFIG_TC=y/# CONFIG_TC is not set/' "${bb_dir}/.config"
    sed -i 's/^CONFIG_SHA1_HWACCEL=y/# CONFIG_SHA1_HWACCEL is not set/' "${bb_dir}/.config"
    sed -i 's/^CONFIG_SHA256_HWACCEL=y/# CONFIG_SHA256_HWACCEL is not set/' "${bb_dir}/.config"
    sed -i 's/^CONFIG_FEATURE_UTMP=y/# CONFIG_FEATURE_UTMP is not set/' "${bb_dir}/.config"
    sed -i 's/^CONFIG_FEATURE_WTMP=y/# CONFIG_FEATURE_WTMP is not set/' "${bb_dir}/.config"
    make -C "${bb_dir}" -j"$(nproc)" \
        CC="${cc}" \
        AR="${LLVM_AR}" \
        STRIP="${LLVM_STRIP}" \
        HOSTCC=gcc \
        EXTRA_CFLAGS="-O2 -DANDROID" \
        EXTRA_LDFLAGS="${PAGE_ALIGN_LDFLAGS}" \
        busybox
    cp "${bb_dir}/busybox" "${out_dir}/libbusybox.so"
    "${LLVM_STRIP}" --strip-all "${out_dir}/libbusybox.so"
    verify_16k_alignment "${out_dir}/libbusybox.so"

    echo "[done] Installed 16 KB aligned binaries to ${out_dir}:"
    ls -lh "${out_dir}"
}

fetch_sources
for abi in "${BUILD_ABIS[@]}"; do
    build_for_abi "${abi}"
done

echo "All native binaries built and verified with 16 KB ELF page alignment."
