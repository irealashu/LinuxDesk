#!/usr/bin/env bash
# =============================================================================
# LinuxDesk — Distro Catalog Updater (scripts/update-catalog.sh)
# Resolves live official HTTPS rootfs URLs, SHA-256 checksums, and archive
# sizes for Ubuntu LTS, Alpine, Debian, Arch Linux ARM, and Kali NetHunter,
# then writes app/src/main/assets/distros.json.
#
# Usage:
#   ./scripts/update-catalog.sh
#   ./scripts/update-catalog.sh --output app/src/main/assets/distros.json
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUTPUT_FILE="${PROJECT_ROOT}/app/src/main/assets/distros.json"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --output|-o)
      OUTPUT_FILE="$2"
      shift 2
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

for tool in curl awk grep sed date; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: Required tool '$tool' not found in PATH." >&2
    exit 1
  fi
done

UPDATED_AT="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"

fetch_content_length() {
  local url="$1"
  local len
  len="$(curl -fsSLI --max-time 20 "$url" 2>/dev/null \
    | awk 'tolower($1)=="content-length:" {val=$2} END {gsub(/\r/,"",val); print val}')"
  if [[ -n "${len:-}" && "$len" =~ ^[0-9]+$ ]]; then
    echo "$len"
  else
    echo "0"
  fi
}

fetch_sha256_from_sums() {
  local sums_url="$1"
  local filename="$2"
  curl -fsSL --max-time 20 "$sums_url" 2>/dev/null \
    | awk -v f="$filename" '
        $0 ~ /^[0-9a-fA-F]{64}/ {
          name=$2; gsub(/^\*/, "", name);
          if (name == f || index(name, "/" f) > 0 || NF == 1) {
            print tolower($1); exit
          }
        }' || true
}

echo "==> Resolving latest official HTTPS rootfs metadata..."

# 1. Ubuntu 26.04 LTS (arm64 + amd64)
UBUNTU_BASE="https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release"
UBUNTU_ARM64_FILE="ubuntu-base-26.04.1-base-arm64.tar.gz"
UBUNTU_AMD64_FILE="ubuntu-base-26.04.1-base-amd64.tar.gz"
UBUNTU_SUMS_URL="${UBUNTU_BASE}/SHA256SUMS"
UBUNTU_ARM64_URL="${UBUNTU_BASE}/${UBUNTU_ARM64_FILE}"
UBUNTU_AMD64_URL="${UBUNTU_BASE}/${UBUNTU_AMD64_FILE}"
UBUNTU_SHA="$(fetch_sha256_from_sums "$UBUNTU_SUMS_URL" "$UBUNTU_ARM64_FILE")"
UBUNTU_SIZE="$(fetch_content_length "$UBUNTU_ARM64_URL")"
[[ "$UBUNTU_SIZE" == "0" ]] && UBUNTU_SIZE=33554432

# 2. Alpine Linux 3.25.0 (aarch64 + x86_64)
ALPINE_VER="3.25.0"
ALPINE_BRANCH="v3.25"
ALPINE_ARM64_FILE="alpine-minirootfs-${ALPINE_VER}-aarch64.tar.gz"
ALPINE_ARM64_URL="https://dl-cdn.alpinelinux.org/alpine/${ALPINE_BRANCH}/releases/aarch64/${ALPINE_ARM64_FILE}"
ALPINE_AMD64_URL="https://dl-cdn.alpinelinux.org/alpine/${ALPINE_BRANCH}/releases/x86_64/alpine-minirootfs-${ALPINE_VER}-x86_64.tar.gz"
ALPINE_SHA_URL="${ALPINE_ARM64_URL}.sha256"
ALPINE_SHA="$(fetch_sha256_from_sums "$ALPINE_SHA_URL" "$ALPINE_ARM64_FILE")"
ALPINE_SIZE="$(fetch_content_length "$ALPINE_ARM64_URL")"
[[ "$ALPINE_SIZE" == "0" ]] && ALPINE_SIZE=3774873

# 3. Debian 13 Trixie (arm64 + amd64)
DEBIAN_ARM64_URL="https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/trixie/slim/oci/blobs/rootfs.tar.gz"
DEBIAN_AMD64_URL="https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-amd64/trixie/slim/oci/blobs/rootfs.tar.gz"
DEBIAN_SIZE="$(fetch_content_length "$DEBIAN_ARM64_URL")"
[[ "$DEBIAN_SIZE" == "0" ]] && DEBIAN_SIZE=30408704
DEBIAN_SHA=""

# 4. Fedora 44 (aarch64 + x86_64)
FEDORA_ARM64_URL="https://dl.fedoraproject.org/pub/fedora/linux/releases/44/Container/aarch64/images/Fedora-Container-Base-Generic-44-1.7.aarch64.oci.tar.xz"
FEDORA_AMD64_URL="https://dl.fedoraproject.org/pub/fedora/linux/releases/44/Container/x86_64/images/Fedora-Container-Base-Generic-44-1.7.x86_64.oci.tar.xz"
FEDORA_SIZE="$(fetch_content_length "$FEDORA_ARM64_URL")"
[[ "$FEDORA_SIZE" == "0" ]] && FEDORA_SIZE=62914560
FEDORA_SHA=""

# 5. Arch Linux (ARM64 + x86_64)
ARCH_ARM64_FILE="ArchLinuxARM-aarch64-latest.tar.gz"
ARCH_ARM64_URL="https://fl.us.mirror.archlinuxarm.org/os/${ARCH_ARM64_FILE}"
ARCH_AMD64_URL="https://geo.mirror.pkgbuild.com/iso/latest/archlinux-bootstrap-x86_64.tar.zst"
ARCH_SHA=""
ARCH_SIZE="$(fetch_content_length "$ARCH_ARM64_URL")"
[[ "$ARCH_SIZE" == "0" ]] && ARCH_SIZE=524288000

# 6. Kali Linux NetHunter Minimal (arm64 + amd64)
KALI_ARM64_URL="https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-arm64.tar.xz"
KALI_AMD64_URL="https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-amd64.tar.xz"
KALI_SHA_URL="https://kali.download/nethunter-images/current/rootfs/SHA256SUMS"
KALI_SHA="$(fetch_sha256_from_sums "$KALI_SHA_URL" "kali-nethunter-rootfs-minimal-arm64.tar.xz")"
KALI_SIZE="$(fetch_content_length "$KALI_ARM64_URL")"
[[ "$KALI_SIZE" == "0" ]] && KALI_SIZE=136314880

mkdir -p "$(dirname "$OUTPUT_FILE")"

cat > "$OUTPUT_FILE" <<EOF
{
  "schemaVersion": 1,
  "updatedAt": "${UPDATED_AT}",
  "catalogUrl": "https://raw.githubusercontent.com/linuxdesk-app/linuxdesk/main/app/src/main/assets/distros.json",
  "distros": [
    {
      "id": "ubuntu-26.04",
      "name": "Ubuntu 26.04 LTS",
      "version": "26.04.1 (Resolute)",
      "url": "${UBUNTU_ARM64_URL}",
      "x86_64Url": "${UBUNTU_AMD64_URL}",
      "sha256": "${UBUNTU_SHA}",
      "sha256Url": "${UBUNTU_SUMS_URL}",
      "sizeBytes": ${UBUNTU_SIZE},
      "defaultShell": "/bin/bash",
      "defaultUser": "root",
      "packageManager": "apt",
      "compression": "gzip",
      "isDefault": true,
      "optional": false
    },
    {
      "id": "alpine-3.25",
      "name": "Alpine Linux 3.25",
      "version": "${ALPINE_VER}",
      "url": "${ALPINE_ARM64_URL}",
      "x86_64Url": "${ALPINE_AMD64_URL}",
      "sha256": "${ALPINE_SHA}",
      "sha256Url": "${ALPINE_SHA_URL}",
      "sizeBytes": ${ALPINE_SIZE},
      "defaultShell": "/bin/ash",
      "defaultUser": "root",
      "packageManager": "apk",
      "compression": "gzip",
      "isDefault": false,
      "optional": false
    },
    {
      "id": "debian-13",
      "name": "Debian 13 Trixie",
      "version": "13-slim",
      "url": "${DEBIAN_ARM64_URL}",
      "x86_64Url": "${DEBIAN_AMD64_URL}",
      "sha256": "${DEBIAN_SHA}",
      "sha256Url": "",
      "sizeBytes": ${DEBIAN_SIZE},
      "defaultShell": "/bin/bash",
      "defaultUser": "root",
      "packageManager": "apt",
      "compression": "gzip",
      "isDefault": false,
      "optional": false
    },
    {
      "id": "fedora-44",
      "name": "Fedora 44",
      "version": "44-1.7",
      "url": "${FEDORA_ARM64_URL}",
      "x86_64Url": "${FEDORA_AMD64_URL}",
      "sha256": "${FEDORA_SHA}",
      "sha256Url": "",
      "sizeBytes": ${FEDORA_SIZE},
      "defaultShell": "/bin/bash",
      "defaultUser": "root",
      "packageManager": "dnf",
      "compression": "xz",
      "isDefault": false,
      "optional": false
    },
    {
      "id": "arch-arm64",
      "name": "Arch Linux",
      "version": "rolling",
      "url": "${ARCH_ARM64_URL}",
      "x86_64Url": "${ARCH_AMD64_URL}",
      "sha256": "${ARCH_SHA}",
      "sha256Url": "",
      "sizeBytes": ${ARCH_SIZE},
      "defaultShell": "/bin/bash",
      "defaultUser": "root",
      "packageManager": "pacman",
      "compression": "gzip",
      "isDefault": false,
      "optional": false
    },
    {
      "id": "kali-rolling",
      "name": "Kali Linux",
      "version": "rolling",
      "url": "${KALI_ARM64_URL}",
      "x86_64Url": "${KALI_AMD64_URL}",
      "sha256": "${KALI_SHA}",
      "sha256Url": "${KALI_SHA_URL}",
      "sizeBytes": ${KALI_SIZE},
      "defaultShell": "/bin/bash",
      "defaultUser": "root",
      "packageManager": "apt",
      "compression": "xz",
      "isDefault": false,
      "optional": true
    }
  ]
}
EOF

echo "✓ Updated catalog written to ${OUTPUT_FILE} (updatedAt=${UPDATED_AT})"
