#include "AirPlayServer.hpp"
#include "BinaryPlist.hpp"
#include "crypto/monocypher.h"
#include "crypto/monocypher-ed25519.h"
#include "crypto/aes128_ctr.h"
extern "C" {
#include "playfair/playfair.h"
}

#include <android/log.h>
#include <arpa/inet.h>
#include <cerrno>
#include <fcntl.h>
#include <netinet/in.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <sstream>

#define LOG_TAG "AirPlayServer"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

const unsigned char FP_REPLY_MESSAGE[4][142] = {
    {0x46,0x50,0x4c,0x59,0x03,0x01,0x02,0x00,0x00,0x00,0x00,0x82,0x02,0x00,0x0f,0x9f,0x3f,0x9e,0x0a,0x25,0x21,0xdb,0xdf,0x31,0x2a,0xb2,0xbf,0xb2,0x9e,0x8d,0x23,0x2b,0x63,0x76,0xa8,0xc8,0x18,0x70,0x1d,0x22,0xae,0x93,0xd8,0x27,0x37,0xfe,0xaf,0x9d,0xb4,0xfd,0xf4,0x1c,0x2d,0xba,0x9d,0x1f,0x49,0xca,0xaa,0xbf,0x65,0x91,0xac,0x1f,0x7b,0xc6,0xf7,0xe0,0x66,0x3d,0x21,0xaf,0xe0,0x15,0x65,0x95,0x3e,0xab,0x81,0xf4,0x18,0xce,0xed,0x09,0x5a,0xdb,0x7c,0x3d,0x0e,0x25,0x49,0x09,0xa7,0x98,0x31,0xd4,0x9c,0x39,0x82,0x97,0x34,0x34,0xfa,0xcb,0x42,0xc6,0x3a,0x1c,0xd9,0x11,0xa6,0xfe,0x94,0x1a,0x8a,0x6d,0x4a,0x74,0x3b,0x46,0xc3,0xa7,0x64,0x9e,0x44,0xc7,0x89,0x55,0xe4,0x9d,0x81,0x55,0x00,0x95,0x49,0xc4,0xe2,0xf7,0xa3,0xf6,0xd5,0xba},
    {0x46,0x50,0x4c,0x59,0x03,0x01,0x02,0x00,0x00,0x00,0x00,0x82,0x02,0x01,0xcf,0x32,0xa2,0x57,0x14,0xb2,0x52,0x4f,0x8a,0xa0,0xad,0x7a,0xf1,0x64,0xe3,0x7b,0xcf,0x44,0x24,0xe2,0x00,0x04,0x7e,0xfc,0x0a,0xd6,0x7a,0xfc,0xd9,0x5d,0xed,0x1c,0x27,0x30,0xbb,0x59,0x1b,0x96,0x2e,0xd6,0x3a,0x9c,0x4d,0xed,0x88,0xba,0x8f,0xc7,0x8d,0xe6,0x4d,0x91,0xcc,0xfd,0x5c,0x7b,0x56,0xda,0x88,0xe3,0x1f,0x5c,0xce,0xaf,0xc7,0x43,0x19,0x95,0xa0,0x16,0x65,0xa5,0x4e,0x19,0x39,0xd2,0x5b,0x94,0xdb,0x64,0xb9,0xe4,0x5d,0x8d,0x06,0x3e,0x1e,0x6a,0xf0,0x7e,0x96,0x56,0x16,0x2b,0x0e,0xfa,0x40,0x42,0x75,0xea,0x5a,0x44,0xd9,0x59,0x1c,0x72,0x56,0xb9,0xfb,0xe6,0x51,0x38,0x98,0xb8,0x02,0x27,0x72,0x19,0x88,0x57,0x16,0x50,0x94,0x2a,0xd9,0x46,0x68,0x8a},
    {0x46,0x50,0x4c,0x59,0x03,0x01,0x02,0x00,0x00,0x00,0x00,0x82,0x02,0x02,0xc1,0x69,0xa3,0x52,0xee,0xed,0x35,0xb1,0x8c,0xdd,0x9c,0x58,0xd6,0x4f,0x16,0xc1,0x51,0x9a,0x89,0xeb,0x53,0x17,0xbd,0x0d,0x43,0x36,0xcd,0x68,0xf6,0x38,0xff,0x9d,0x01,0x6a,0x5b,0x52,0xb7,0xfa,0x92,0x16,0xb2,0xb6,0x54,0x82,0xc7,0x84,0x44,0x11,0x81,0x21,0xa2,0xc7,0xfe,0xd8,0x3d,0xb7,0x11,0x9e,0x91,0x82,0xaa,0xd7,0xd1,0x8c,0x70,0x63,0xe2,0xa4,0x57,0x55,0x59,0x10,0xaf,0x9e,0x0e,0xfc,0x76,0x34,0x7d,0x16,0x40,0x43,0x80,0x7f,0x58,0x1e,0xe4,0xfb,0xe4,0x2c,0xa9,0xde,0xdc,0x1b,0x5e,0xb2,0xa3,0xaa,0x3d,0x2e,0xcd,0x59,0xe7,0xee,0xe7,0x0b,0x36,0x29,0xf2,0x2a,0xfd,0x16,0x1d,0x87,0x73,0x53,0xdd,0xb9,0x9a,0xdc,0x8e,0x07,0x00,0x6e,0x56,0xf8,0x50,0xce},
    {0x46,0x50,0x4c,0x59,0x03,0x01,0x02,0x00,0x00,0x00,0x00,0x82,0x02,0x03,0x90,0x01,0xe1,0x72,0x7e,0x0f,0x57,0xf9,0xf5,0x88,0x0d,0xb1,0x04,0xa6,0x25,0x7a,0x23,0xf5,0xcf,0xff,0x1a,0xbb,0xe1,0xe9,0x30,0x45,0x25,0x1a,0xfb,0x97,0xeb,0x9f,0xc0,0x01,0x1e,0xbe,0x0f,0x3a,0x81,0xdf,0x5b,0x69,0x1d,0x76,0xac,0xb2,0xf7,0xa5,0xc7,0x08,0xe3,0xd3,0x28,0xf5,0x6b,0xb3,0x9d,0xbd,0xe5,0xf2,0x9c,0x8a,0x17,0xf4,0x81,0x48,0x7e,0x3a,0xe8,0x63,0xc6,0x78,0x32,0x54,0x22,0xe6,0xf7,0x8e,0x16,0x6d,0x18,0xaa,0x7f,0xd6,0x36,0x25,0x8b,0xce,0x28,0x72,0x6f,0x66,0x1f,0x73,0x88,0x93,0xce,0x44,0x31,0x1e,0x4b,0xe6,0xc0,0x53,0x51,0x93,0xe5,0xef,0x72,0xe8,0x68,0x62,0x33,0x72,0x9c,0x22,0x7d,0x82,0x0c,0x99,0x94,0x45,0xd8,0x92,0x46,0xc8,0xc3,0x59}
};
const unsigned char FP_HEADER[12] = {0x46,0x50,0x4c,0x59,0x03,0x01,0x04,0x00,0x00,0x00,0x00,0x14};

std::string toLower(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return s;
}

std::string trim(const std::string& s) {
    size_t start = s.find_first_not_of(" \t\r\n");
    if (start == std::string::npos) return "";
    size_t end = s.find_last_not_of(" \t\r\n");
    return s.substr(start, end - start + 1);
}

std::string extractQueryParam(const std::string& target, const std::string& key) {
    auto qPos = target.find('?');
    if (qPos == std::string::npos) return "";
    std::string query = target.substr(qPos + 1);
    std::istringstream iss(query);
    std::string pair;
    while (std::getline(iss, pair, '&')) {
        auto eqPos = pair.find('=');
        if (eqPos != std::string::npos && pair.substr(0, eqPos) == key) {
            return pair.substr(eqPos + 1);
        }
    }
    return "";
}

std::string extractXmlPlistString(const std::string& xml, const std::string& keyName) {
    std::string keyTag = "<key>" + keyName + "</key>";
    auto pos = xml.find(keyTag);
    if (pos == std::string::npos) return "";
    auto strStart = xml.find("<string>", pos);
    auto strEnd = xml.find("</string>", pos);
    if (strStart == std::string::npos || strEnd == std::string::npos || strEnd <= strStart) {
        return "";
    }
    strStart += 8;
    return xml.substr(strStart, strEnd - strStart);
}

double extractXmlPlistNumber(const std::string& xml, const std::string& keyName) {
    std::string keyTag = "<key>" + keyName + "</key>";
    auto pos = xml.find(keyTag);
    if (pos == std::string::npos) return 0.0;
    auto realStart = xml.find("<real>", pos);
    auto realEnd = xml.find("</real>", pos);
    if (realStart != std::string::npos && realEnd != std::string::npos && realEnd > realStart) {
        try {
            return std::stod(xml.substr(realStart + 6, realEnd - (realStart + 6)));
        } catch (...) {
            return 0.0;
        }
    }
    return 0.0;
}

} // namespace

AirPlayServer::AirPlayServer(
    std::string deviceName,
    std::string deviceId,
    std::string piUuid,
    int port,
    AirPlayEventListener* listener
) : deviceName_(std::move(deviceName)),
    deviceId_(std::move(deviceId)),
    piUuid_(std::move(piUuid)),
    port_(port),
    listener_(listener) {
    uint8_t digest[64]{};
    crypto_sha512(digest, reinterpret_cast<const uint8_t*>(deviceId_.data()), deviceId_.size());
    uint8_t seed[32]{};
    memcpy(seed, digest, 32);
    crypto_ed25519_key_pair(ed25519Secret_, ed25519Public_, seed);
}

AirPlayServer::~AirPlayServer() {
    stop();
}

std::string AirPlayServer::getPublicKeyHex() const {
    static const char hex[] = "0123456789abcdef";
    std::string out;
    out.reserve(64);
    for (uint8_t b : ed25519Public_) {
        out.push_back(hex[(b >> 4) & 0x0F]);
        out.push_back(hex[b & 0x0F]);
    }
    return out;
}

bool AirPlayServer::start() {
    if (running_.load()) return true;

    serverFd_ = socket(AF_INET, SOCK_STREAM, 0);
    if (serverFd_ < 0) {
        LOGE("Failed to create socket");
        return false;
    }

    int opt = 1;
    setsockopt(serverFd_, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons(static_cast<uint16_t>(port_));

    if (bind(serverFd_, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) < 0) {
        LOGE("Failed to bind port %d", port_);
        close(serverFd_);
        serverFd_ = -1;
        return false;
    }

    if (listen(serverFd_, 16) < 0) {
        LOGE("Failed to listen on port %d", port_);
        close(serverFd_);
        serverFd_ = -1;
        return false;
    }

    running_.store(true);
    workerThread_ = std::thread(&AirPlayServer::serverLoop, this);
    auxThread_ = std::thread(&AirPlayServer::auxPortsLoop, this);
    LOGI("AirPlayServer listening on port %d (pk=%s)", port_, getPublicKeyHex().c_str());
    return true;
}

void AirPlayServer::stop() {
    if (!running_.exchange(false)) return;
    if (serverFd_ >= 0) {
        shutdown(serverFd_, SHUT_RDWR);
        close(serverFd_);
        serverFd_ = -1;
    }
    auto closeFd = [](int& fd) {
        if (fd >= 0) {
            shutdown(fd, SHUT_RDWR);
            close(fd);
            fd = -1;
        }
    };
    closeFd(timingUdpFd_);
    closeFd(mirrorTcpFd_);
    closeFd(audioDataUdpFd_);
    closeFd(audioCtrlUdpFd_);
    if (workerThread_.joinable()) {
        workerThread_.join();
    }
    if (auxThread_.joinable()) {
        auxThread_.join();
    }
    LOGI("AirPlayServer stopped");
}

void AirPlayServer::updatePlaybackState(double positionSeconds, double durationSeconds, bool isPlaying) {
    std::lock_guard<std::mutex> lock(stateMutex_);
    positionSeconds_ = positionSeconds;
    durationSeconds_ = durationSeconds;
    isPlaying_ = isPlaying;
}

void AirPlayServer::auxPortsLoop() {
    auto bindUdp = [](int port) -> int {
        int fd = socket(AF_INET, SOCK_DGRAM, 0);
        if (fd < 0) return -1;
        int opt = 1;
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));
        sockaddr_in a{};
        a.sin_family = AF_INET;
        a.sin_addr.s_addr = htonl(INADDR_ANY);
        a.sin_port = htons(static_cast<uint16_t>(port));
        if (bind(fd, reinterpret_cast<sockaddr*>(&a), sizeof(a)) < 0) {
            close(fd);
            return -1;
        }
        return fd;
    };

    auto bindTcp = [](int port) -> int {
        int fd = socket(AF_INET, SOCK_STREAM, 0);
        if (fd < 0) return -1;
        int opt = 1;
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));
        sockaddr_in a{};
        a.sin_family = AF_INET;
        a.sin_addr.s_addr = htonl(INADDR_ANY);
        a.sin_port = htons(static_cast<uint16_t>(port));
        if (bind(fd, reinterpret_cast<sockaddr*>(&a), sizeof(a)) < 0 || listen(fd, 8) < 0) {
            close(fd);
            return -1;
        }
        return fd;
    };

    timingUdpFd_ = bindUdp(7010);
    audioDataUdpFd_ = bindUdp(7002);
    audioCtrlUdpFd_ = bindUdp(7003);
    mirrorTcpFd_ = bindTcp(7100);

    while (running_.load()) {
        std::vector<pollfd> fds;
        auto addFd = [&](int fd) {
            if (fd >= 0) fds.push_back(pollfd{fd, POLLIN, 0});
        };
        addFd(timingUdpFd_);
        addFd(audioDataUdpFd_);
        addFd(audioCtrlUdpFd_);
        addFd(mirrorTcpFd_);

        if (fds.empty()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
            continue;
        }

        int ret = poll(fds.data(), static_cast<nfds_t>(fds.size()), 250);
        if (ret <= 0) continue;

        for (const auto& pfd : fds) {
            if (!(pfd.revents & POLLIN)) continue;
            if (pfd.fd == timingUdpFd_) {
                uint8_t pkt[64]{};
                sockaddr_in src{};
                socklen_t slen = sizeof(src);
                ssize_t n = recvfrom(timingUdpFd_, pkt, sizeof(pkt), 0, reinterpret_cast<sockaddr*>(&src), &slen);
                if (n >= 32) {
                    pkt[1] = 0x53;
                    uint8_t orig[8];
                    memcpy(orig, pkt + 24, 8);
                    memcpy(pkt + 8, orig, 8);
                    sendto(timingUdpFd_, pkt, static_cast<size_t>(n), 0, reinterpret_cast<sockaddr*>(&src), slen);
                }
            } else if (pfd.fd == audioDataUdpFd_) {
                uint8_t buf[4096];
                ssize_t n = recv(pfd.fd, buf, sizeof(buf), 0);
                if (n > 12) {
                    processAudioRtpPacket(buf, static_cast<size_t>(n));
                }
            } else if (pfd.fd == audioCtrlUdpFd_) {
                uint8_t buf[4096];
                ssize_t n = recv(pfd.fd, buf, sizeof(buf), 0);
                if (n > 16 && (buf[1] & 0x7F) == 0x56) {
                    processAudioRtpPacket(buf + 4, static_cast<size_t>(n - 4));
                }
            } else if (pfd.fd == mirrorTcpFd_) {
                int cfd = accept(mirrorTcpFd_, nullptr, nullptr);
                if (cfd >= 0) {
                    LOGI("Mirror stream TCP client connected on 7100");
                    std::thread([this, cfd]() {
                        handleMirrorClient(cfd);
                        close(cfd);
                    }).detach();
                }
            }
        }
    }
}

void AirPlayServer::processAudioRtpPacket(const uint8_t* pkt, size_t len) {
    if (len <= 12) return;
    if ((pkt[1] & 0x7F) != 0x60) return;

    size_t payloadLen = len - 12;
    const uint8_t* payload = pkt + 12;
    if (payloadLen == 4 && payload[0] == 0x00 && payload[1] == 0x68 &&
        payload[2] == 0x34 && payload[3] == 0x00) {
        return;
    }

    uint16_t seq = static_cast<uint16_t>((pkt[2] << 8) | pkt[3]);
    std::vector<uint8_t> decrypted(payloadLen);
    static int audioLogCount = 0;
    {
        std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
        if (!audioActive_ || !hasMirrorBaseAesKey_ || !hasAudioAesIv_) return;
        if (audioSeqInit_ && static_cast<int16_t>(seq - audioLastSeq_) <= 0) {
            return;
        }
        audioLastSeq_ = seq;
        audioSeqInit_ = true;
        aes128_cbc_decrypt(mirrorBaseAesKey_, audioAesIv_, payload, decrypted.data(), payloadLen);
        if (audioLogCount < 8) {
            ++audioLogCount;
            LOGI("Audio pkt #%d seq=%u len=%zu hdr=[%02x %02x] dec=[%02x %02x %02x %02x]",
                 audioLogCount, seq, payloadLen, pkt[0], pkt[1],
                 payloadLen > 0 ? decrypted[0] : 0,
                 payloadLen > 1 ? decrypted[1] : 0,
                 payloadLen > 2 ? decrypted[2] : 0,
                 payloadLen > 3 ? decrypted[3] : 0);
        }
    }

    if (listener_) {
        listener_->onAudioFrame(decrypted);
    }
}

void AirPlayServer::handleMirrorClient(int clientFd) {
    auto readExact = [this, clientFd](uint8_t* dst, size_t len) -> bool {
        size_t got = 0;
        while (got < len && running_.load()) {
            ssize_t n = recv(clientFd, dst + got, len - got, 0);
            if (n <= 0) return false;
            got += static_cast<size_t>(n);
        }
        return got == len;
    };

    uint8_t header[128]{};
    bool started = false;
    int lastW = 0;
    int lastH = 0;
    std::vector<uint8_t> pendingSpsPps;
    static const uint8_t nalStart[4] = {0x00, 0x00, 0x00, 0x01};

    while (running_.load()) {
        if (!readExact(header, 128)) break;

        uint32_t payloadSize = 0;
        memcpy(&payloadSize, header, 4);
        if (payloadSize > 16 * 1024 * 1024) {
            LOGE("Mirror invalid payload size %u", payloadSize);
            break;
        }

        std::vector<uint8_t> payload(payloadSize);
        if (payloadSize > 0 && !readExact(payload.data(), payloadSize)) break;

        uint8_t packetType = header[4];
        if (packetType == 0x01) {
            float widthSrc = 0.0f, heightSrc = 0.0f;
            memcpy(&widthSrc, header + 40, 4);
            memcpy(&heightSrc, header + 44, 4);
            int w = static_cast<int>(widthSrc);
            int h = static_cast<int>(heightSrc);
            if (w <= 0 || h <= 0) {
                w = 1920;
                h = 1080;
            }
            if (payloadSize >= 11) {
                uint16_t spsLen = static_cast<uint16_t>((payload[6] << 8) | payload[7]);
                if (static_cast<size_t>(spsLen) + 11 <= payloadSize) {
                    uint16_t ppsLen = static_cast<uint16_t>((payload[9 + spsLen] << 8) | payload[10 + spsLen]);
                    if (static_cast<size_t>(spsLen) + 11 + ppsLen <= payloadSize) {
                        pendingSpsPps.clear();
                        pendingSpsPps.insert(pendingSpsPps.end(), nalStart, nalStart + 4);
                        pendingSpsPps.insert(pendingSpsPps.end(), payload.begin() + 8, payload.begin() + 8 + spsLen);
                        pendingSpsPps.insert(pendingSpsPps.end(), nalStart, nalStart + 4);
                        pendingSpsPps.insert(
                            pendingSpsPps.end(),
                            payload.begin() + 11 + spsLen,
                            payload.begin() + 11 + spsLen + ppsLen
                        );
                        LOGI("Mirror SPS/PPS config: %dx%d (sps=%u pps=%u)", w, h, spsLen, ppsLen);
                        if (listener_) {
                            listener_->onMirrorVideoFrame(pendingSpsPps, true);
                            if (!started || w != lastW || h != lastH) {
                                listener_->onMirrorStart(w, h);
                                started = true;
                                lastW = w;
                                lastH = h;
                            }
                        }
                    }
                }
            }
        } else if (packetType == 0x00 && payloadSize > 4) {
            std::vector<uint8_t> decrypted(payloadSize);
            {
                std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                if (!mirrorCtrReady_) continue;
                aes128_ctr_stream_xor(&mirrorCtrCtx_, payload.data(), decrypted.data(), payloadSize);
            }

            std::vector<uint8_t> annexB;
            annexB.reserve(pendingSpsPps.size() + payloadSize);
            if (!pendingSpsPps.empty()) {
                annexB.insert(annexB.end(), pendingSpsPps.begin(), pendingSpsPps.end());
                pendingSpsPps.clear();
            }

            size_t off = 0;
            bool valid = true;
            while (off + 4 <= payloadSize) {
                uint32_t nalLen = (static_cast<uint32_t>(decrypted[off]) << 24) |
                                  (static_cast<uint32_t>(decrypted[off + 1]) << 16) |
                                  (static_cast<uint32_t>(decrypted[off + 2]) << 8) |
                                  static_cast<uint32_t>(decrypted[off + 3]);
                if (nalLen == 0 || off + 4 + nalLen > payloadSize) {
                    valid = false;
                    break;
                }
                if (decrypted[off + 4] & 0x80) {
                    valid = false;
                    break;
                }
                annexB.insert(annexB.end(), nalStart, nalStart + 4);
                annexB.insert(annexB.end(), decrypted.begin() + off + 4, decrypted.begin() + off + 4 + nalLen);
                off += 4 + nalLen;
            }
            if (!valid || off != payloadSize) {
                LOGE("Mirror NAL decryption/framing mismatch (size=%u off=%zu)", payloadSize, off);
                continue;
            }
            if (listener_ && !annexB.empty()) {
                if (!started) {
                    listener_->onMirrorStart(1920, 1080);
                    started = true;
                }
                listener_->onMirrorVideoFrame(annexB, false);
            }
        }
    }

    LOGI("Mirror stream TCP client disconnected");
    if (started && listener_) {
        listener_->onMirrorStop();
    }
}

void AirPlayServer::serverLoop() {
    while (running_.load()) {
        pollfd pfd{};
        pfd.fd = serverFd_;
        pfd.events = POLLIN;
        int ret = poll(&pfd, 1, 250);
        if (ret <= 0) continue;

        sockaddr_in clientAddr{};
        socklen_t len = sizeof(clientAddr);
        int clientFd = accept(serverFd_, reinterpret_cast<sockaddr*>(&clientAddr), &len);
        if (clientFd < 0) continue;

        std::thread([this, clientFd]() {
            handleClient(clientFd);
            close(clientFd);
        }).detach();
    }
}

void AirPlayServer::handleClient(int clientFd) {
    std::string buffer;
    char chunk[4096];

    while (running_.load()) {
        size_t headerEnd = buffer.find("\r\n\r\n");
        while (headerEnd == std::string::npos) {
            ssize_t n = recv(clientFd, chunk, sizeof(chunk), 0);
            if (n <= 0) {
                LOGI("Client disconnected on header read (n=%zd, errno=%d)", n, errno);
                return;
            }
            buffer.append(chunk, static_cast<size_t>(n));
            headerEnd = buffer.find("\r\n\r\n");
            if (buffer.size() > 65536 && headerEnd == std::string::npos) return;
        }

        std::string headerBlock = buffer.substr(0, headerEnd);
        buffer.erase(0, headerEnd + 4);

        std::istringstream headerStream(headerBlock);
        std::string requestLine;
        std::getline(headerStream, requestLine);
        requestLine = trim(requestLine);

        std::istringstream reqIss(requestLine);
        std::string method, target, version;
        reqIss >> method >> target >> version;

        std::string contentType;
        std::string cseq;
        size_t contentLength = 0;
        std::string line;
        while (std::getline(headerStream, line)) {
            line = trim(line);
            auto colon = line.find(':');
            if (colon == std::string::npos) continue;
            std::string key = toLower(trim(line.substr(0, colon)));
            std::string val = trim(line.substr(colon + 1));
            if (key == "content-length") {
                try {
                    contentLength = static_cast<size_t>(std::stoul(val));
                } catch (...) {
                    contentLength = 0;
                }
            } else if (key == "content-type") {
                contentType = toLower(val);
            } else if (key == "cseq") {
                cseq = val;
            }
        }

        std::string proto = (version.rfind("RTSP/", 0) == 0) ? version : "HTTP/1.1";

        if (contentLength > 16 * 1024 * 1024) return;

        while (buffer.size() < contentLength) {
            ssize_t n = recv(clientFd, chunk, sizeof(chunk), 0);
            if (n <= 0) {
                LOGI("Client disconnected on body read (n=%zd, errno=%d)", n, errno);
                return;
            }
            buffer.append(chunk, static_cast<size_t>(n));
        }

        std::string body = buffer.substr(0, contentLength);
        buffer.erase(0, contentLength);

        std::string path = target;
        auto qPos = target.find('?');
        if (qPos != std::string::npos) {
            path = target.substr(0, qPos);
        }

        LOGI("Request: %s %s %s (cseq=%s, len=%zu, ct=%s)",
             method.c_str(), target.c_str(), proto.c_str(), cseq.c_str(), contentLength, contentType.c_str());

        if (method == "OPTIONS") {
            sendHttpResponse(
                clientFd, proto, cseq, 200, "OK", "", "",
                "Public: ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER\r\n"
            );
        } else if (path == "/info") {
            bool txtOnly = contentType.find("apple-binary-plist") != std::string::npos;
            auto bplistBytes = buildInfoBinaryPlist(txtOnly);
            std::string resp(reinterpret_cast<const char*>(bplistBytes.data()), bplistBytes.size());
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/x-apple-binary-plist", resp);
        } else if (path == "/server-info") {
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "text/x-apple-plist+xml", buildServerInfoPlist());
        } else if (path == "/pair-setup") {
            std::string resp(reinterpret_cast<const char*>(ed25519Public_), sizeof(ed25519Public_));
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/octet-stream", resp);
        } else if (path == "/pair-verify") {
            if (body.size() == 68 && static_cast<uint8_t>(body[0]) == 0x01) {
                const uint8_t* clientEcdhPub = reinterpret_cast<const uint8_t*>(body.data() + 4);
                uint8_t ecdhPriv[32]{};
                int urandom = open("/dev/urandom", O_RDONLY);
                if (urandom >= 0) {
                    read(urandom, ecdhPriv, sizeof(ecdhPriv));
                    close(urandom);
                }
                uint8_t ecdhPub[32]{};
                crypto_x25519_public_key(ecdhPub, ecdhPriv);

                uint8_t sharedSecret[32]{};
                crypto_x25519(sharedSecret, ecdhPriv, clientEcdhPub);
                {
                    std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                    memcpy(ecdhSecret_, sharedSecret, 32);
                    hasEcdhSecret_ = true;
                }

                auto deriveKey = [&](const char* label, uint8_t out16[16]) {
                    uint8_t digest[64]{};
                    crypto_sha512_ctx ctx;
                    crypto_sha512_init(&ctx);
                    crypto_sha512_update(&ctx, reinterpret_cast<const uint8_t*>(label), strlen(label));
                    crypto_sha512_update(&ctx, sharedSecret, sizeof(sharedSecret));
                    crypto_sha512_final(&ctx, digest);
                    memcpy(out16, digest, 16);
                };

                uint8_t aesKey[16]{};
                uint8_t aesIv[16]{};
                deriveKey("Pair-Verify-AES-Key", aesKey);
                deriveKey("Pair-Verify-AES-IV", aesIv);

                uint8_t msg[64]{};
                memcpy(msg, ecdhPub, 32);
                memcpy(msg + 32, clientEcdhPub, 32);

                uint8_t signature[64]{};
                crypto_ed25519_sign(signature, ed25519Secret_, msg, sizeof(msg));

                uint8_t encSig[64]{};
                aes128_ctr_xor(aesKey, aesIv, signature, encSig, sizeof(signature));

                std::string resp;
                resp.reserve(96);
                resp.append(reinterpret_cast<const char*>(ecdhPub), 32);
                resp.append(reinterpret_cast<const char*>(encSig), 64);
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/octet-stream", resp);
            } else {
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/octet-stream", "");
            }
        } else if (path == "/fp-setup") {
            const auto* bytes = reinterpret_cast<const uint8_t*>(body.data());
            uint8_t ver = body.size() > 4 ? bytes[4] : 0;
            uint8_t mode1 = body.size() > 14 ? bytes[14] : 0;
            uint8_t mode2 = body.size() > 12 ? bytes[12] : 0;
            LOGI("fp-setup len=%zu ver=0x%02x m1=%u m2=%u", body.size(), ver, mode1, mode2);
            if (body.size() == 16 && ver == 0x03 && mode1 < 4) {
                std::string resp(reinterpret_cast<const char*>(FP_REPLY_MESSAGE[mode1]), 142);
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/octet-stream", resp);
            } else if (body.size() == 164 && ver == 0x03 && mode2 < 4) {
                {
                    std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                    memcpy(fpKeyMsg_, body.data(), 164);
                    hasFpKeyMsg_ = true;
                }
                std::string resp;
                resp.reserve(32);
                resp.append(reinterpret_cast<const char*>(FP_HEADER), 12);
                resp.append(body.data() + 144, 20);
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "application/octet-stream", resp);
            } else {
                sendHttpResponse(clientFd, proto, cseq, 501, "Not Implemented", "", "");
            }
        } else if (path == "/reverse") {
            sendHttpResponse(
                clientFd, proto, cseq, 101, "Switching Protocols", "", "",
                "Upgrade: PTTH/1.0\r\nConnection: Upgrade\r\n"
            );
            while (running_.load()) {
                pollfd pfd{};
                pfd.fd = clientFd;
                pfd.events = POLLIN;
                int ret = poll(&pfd, 1, 250);
                if (ret > 0) {
                    char drain[512];
                    ssize_t n = recv(clientFd, drain, sizeof(drain), 0);
                    if (n <= 0) break;
                } else if (ret < 0) {
                    break;
                }
            }
            return;
        } else if (path == "/play") {
            std::string url;
            double startPos = 0.0;
            if (parsePlayParameters(contentType, body, url, startPos) && listener_) {
                LOGI("Playing AirPlay media URL: %s (start=%.2f)", url.c_str(), startPos);
                listener_->onPlayMedia(url, startPos);
            } else {
                LOGE("Failed to parse /play body (ct=%s len=%zu)", contentType.c_str(), body.size());
            }
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
        } else if (path == "/rate") {
            std::string val = extractQueryParam(target, "value");
            if (!val.empty() && listener_) {
                try {
                    listener_->onSetRate(std::stod(val));
                } catch (...) {}
            }
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
        } else if (path == "/scrub") {
            if (method == "POST") {
                std::string pos = extractQueryParam(target, "position");
                if (!pos.empty() && listener_) {
                    try {
                        listener_->onSeek(std::stod(pos));
                    } catch (...) {}
                }
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
            } else {
                std::lock_guard<std::mutex> lock(stateMutex_);
                std::ostringstream oss;
                oss << "duration: " << durationSeconds_ << "\nposition: " << positionSeconds_ << "\n";
                sendHttpResponse(clientFd, proto, cseq, 200, "OK", "text/parameters", oss.str());
            }
        } else if (path == "/stop") {
            if (listener_) listener_->onStop();
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
        } else if (path == "/photo") {
            if (!body.empty() && listener_) {
                std::vector<uint8_t> bytes(body.begin(), body.end());
                listener_->onShowPhoto(bytes);
            }
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
        } else if (path == "/playback-info") {
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "text/x-apple-plist+xml", buildPlaybackInfoPlist());
        } else if (method == "SETUP") {
            bplist::SetupRequestInfo setupInfo;
            bplist::parseSetupBinaryPlist(body, setupInfo);
            bplist::Dict respDict;
            if (setupInfo.isTimingSetup) {
                if (setupInfo.eiv.size() == 16) {
                    std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                    memcpy(audioAesIv_, setupInfo.eiv.data(), 16);
                    hasAudioAesIv_ = true;
                }
                if (setupInfo.ekey.size() == 72) {
                    std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                    if (hasFpKeyMsg_) {
                        uint8_t rawAesKey[16]{};
                        playfair_decrypt(
                            fpKeyMsg_,
                            const_cast<unsigned char*>(setupInfo.ekey.data()),
                            rawAesKey
                        );
                        if (hasEcdhSecret_) {
                            uint8_t digest[64]{};
                            crypto_sha512_ctx ctx;
                            crypto_sha512_init(&ctx);
                            crypto_sha512_update(&ctx, rawAesKey, 16);
                            crypto_sha512_update(&ctx, ecdhSecret_, 32);
                            crypto_sha512_final(&ctx, digest);
                            memcpy(mirrorBaseAesKey_, digest, 16);
                        } else {
                            memcpy(mirrorBaseAesKey_, rawAesKey, 16);
                        }
                        hasMirrorBaseAesKey_ = true;
                        LOGI("Derived base mirror/audio AES key");
                    }
                }
                respDict.emplace_back("eventPort", bplist::Value::makeInt(0));
                respDict.emplace_back("timingPort", bplist::Value::makeInt(7010));
            }
            if (setupInfo.hasMirrorStream || setupInfo.hasAudioStream) {
                bplist::Array streams;
                if (setupInfo.hasMirrorStream) {
                    if (setupInfo.streamConnectionId != 0) {
                        std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                        if (hasMirrorBaseAesKey_) {
                            std::string keyLabel = "AirPlayStreamKey" + std::to_string(setupInfo.streamConnectionId);
                            std::string ivLabel = "AirPlayStreamIV" + std::to_string(setupInfo.streamConnectionId);
                            uint8_t keyHash[64]{}, ivHash[64]{};
                            crypto_sha512_ctx ctx;
                            crypto_sha512_init(&ctx);
                            crypto_sha512_update(&ctx, reinterpret_cast<const uint8_t*>(keyLabel.data()), keyLabel.size());
                            crypto_sha512_update(&ctx, mirrorBaseAesKey_, 16);
                            crypto_sha512_final(&ctx, keyHash);

                            crypto_sha512_init(&ctx);
                            crypto_sha512_update(&ctx, reinterpret_cast<const uint8_t*>(ivLabel.data()), ivLabel.size());
                            crypto_sha512_update(&ctx, mirrorBaseAesKey_, 16);
                            crypto_sha512_final(&ctx, ivHash);

                            aes128_ctr_init(&mirrorCtrCtx_, keyHash, ivHash);
                            mirrorCtrReady_ = true;
                            LOGI("Initialized mirror AES-CTR stream (connId=%llu)",
                                 static_cast<unsigned long long>(setupInfo.streamConnectionId));
                        }
                    }
                    streams.push_back(bplist::Value::makeDict({
                        {"dataPort", bplist::Value::makeInt(7100)},
                        {"type", bplist::Value::makeInt(110)}
                    }));
                }
                if (setupInfo.hasAudioStream) {
                    {
                        std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                        audioSeqInit_ = false;
                        audioActive_ = true;
                    }
                    LOGI("Initialized audio stream (ct=%d)", setupInfo.audioCt);
                    if (listener_) {
                        listener_->onAudioStart(setupInfo.audioCt > 0 ? setupInfo.audioCt : 8);
                    }
                    streams.push_back(bplist::Value::makeDict({
                        {"dataPort", bplist::Value::makeInt(7002)},
                        {"controlPort", bplist::Value::makeInt(7003)},
                        {"type", bplist::Value::makeInt(96)}
                    }));
                }
                respDict.emplace_back("streams", bplist::Value::makeArray(std::move(streams)));
            }
            auto respBytes = bplist::serialize(bplist::Value::makeDict(std::move(respDict)));
            std::string respStr(reinterpret_cast<const char*>(respBytes.data()), respBytes.size());
            LOGI("SETUP reply: timing=%d mirror=%d audio=%d",
                 setupInfo.isTimingSetup, setupInfo.hasMirrorStream, setupInfo.hasAudioStream);
            sendHttpResponse(
                clientFd, proto, cseq, 200, "OK",
                "application/x-apple-binary-plist", respStr, "Session: 1\r\n"
            );
        } else if (method == "TEARDOWN") {
            bplist::SetupRequestInfo tdInfo;
            if (bplist::parseSetupBinaryPlist(body, tdInfo)) {
                if (tdInfo.hasAudioStream) {
                    {
                        std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                        audioActive_ = false;
                        audioSeqInit_ = false;
                    }
                    if (listener_) listener_->onAudioStop();
                }
                if (tdInfo.hasMirrorStream && listener_) {
                    listener_->onMirrorStop();
                }
            } else {
                {
                    std::lock_guard<std::mutex> lock(mirrorCryptoMutex_);
                    audioActive_ = false;
                    audioSeqInit_ = false;
                }
                if (listener_) {
                    listener_->onAudioStop();
                    listener_->onMirrorStop();
                }
            }
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "", "Session: 1\r\n");
        } else if (method == "SET_PARAMETER") {
            auto volPos = body.find("volume:");
            if (volPos != std::string::npos && listener_) {
                try {
                    double db = std::stod(trim(body.substr(volPos + 7)));
                    double gain = (db <= -144.0) ? 0.0 : std::clamp(std::pow(10.0, db / 20.0), 0.0, 1.0);
                    listener_->onAudioVolume(gain);
                } catch (...) {}
            }
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "", "Session: 1\r\n");
        } else if (method == "RECORD" || method == "FLUSH") {
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "", "Session: 1\r\n");
        } else {
            sendHttpResponse(clientFd, proto, cseq, 200, "OK", "", "");
        }
    }
}

bool AirPlayServer::parsePlayParameters(
    const std::string& contentType,
    const std::string& body,
    std::string& outUrl,
    double& outStartPosition
) {
    outUrl.clear();
    outStartPosition = 0.0;

    if (contentType.find("xml") != std::string::npos || body.find("<plist") != std::string::npos) {
        outUrl = extractXmlPlistString(body, "Content-Location");
        outStartPosition = extractXmlPlistNumber(body, "Start-Position");
        return !outUrl.empty();
    }

    if (body.rfind("bplist00", 0) == 0) {
        return bplist::extractPlayFieldsFromBinaryPlist(body, outUrl, outStartPosition);
    }

    std::istringstream iss(body);
    std::string line;
    while (std::getline(iss, line)) {
        line = trim(line);
        auto colon = line.find(':');
        if (colon == std::string::npos) continue;
        std::string key = trim(line.substr(0, colon));
        std::string val = trim(line.substr(colon + 1));
        if (key == "Content-Location") {
            outUrl = val;
        } else if (key == "Start-Position") {
            try {
                outStartPosition = std::stod(val);
            } catch (...) {
                outStartPosition = 0.0;
            }
        }
    }
    return !outUrl.empty();
}

std::vector<uint8_t> AirPlayServer::buildTxtAirPlayBytes() const {
    const std::vector<std::string> entries = {
        "deviceid=" + deviceId_,
        "features=0x5A7FFFF7,0x1E",
        "flags=0x4",
        "model=AppleTV3,2",
        "pi=" + piUuid_,
        "pk=" + getPublicKeyHex(),
        "srcvers=220.68",
        "vv=2"
    };
    std::vector<uint8_t> txt;
    for (const auto& entry : entries) {
        if (entry.size() > 255) continue;
        txt.push_back(static_cast<uint8_t>(entry.size()));
        txt.insert(txt.end(), entry.begin(), entry.end());
    }
    return txt;
}

std::vector<uint8_t> AirPlayServer::buildInfoBinaryPlist(bool txtOnly) const {
    if (txtOnly) {
        bplist::Value root = bplist::Value::makeDict({
            {"txtAirPlay", bplist::Value::makeData(buildTxtAirPlayBytes())}
        });
        return bplist::serialize(root);
    }

    std::vector<uint8_t> pkBytes(ed25519Public_, ed25519Public_ + 32);
    bplist::Value root = bplist::Value::makeDict({
        {"deviceID", bplist::Value::makeString(deviceId_)},
        {"macAddress", bplist::Value::makeString(deviceId_)},
        {"pk", bplist::Value::makeData(pkBytes)},
        {"features", bplist::Value::makeInt(130367356919ULL)},
        {"name", bplist::Value::makeString(deviceName_)},
        {"pi", bplist::Value::makeString(piUuid_)},
        {"vv", bplist::Value::makeInt(2)},
        {"statusFlags", bplist::Value::makeInt(68)},
        {"keepAliveLowPower", bplist::Value::makeBool(true)},
        {"keepAliveSendStatsAsBody", bplist::Value::makeBool(true)},
        {"sourceVersion", bplist::Value::makeString("220.68")},
        {"model", bplist::Value::makeString("AppleTV3,2")},
        {"initialVolume", bplist::Value::makeReal(0.0)},
        {"audioLatencies", bplist::Value::makeArray({
            bplist::Value::makeDict({
                {"type", bplist::Value::makeInt(100)},
                {"inputLatencyMicros", bplist::Value::makeInt(0)},
                {"audioType", bplist::Value::makeString("default")},
                {"outputLatencyMicros", bplist::Value::makeBool(false)}
            }),
            bplist::Value::makeDict({
                {"type", bplist::Value::makeInt(101)},
                {"inputLatencyMicros", bplist::Value::makeInt(0)},
                {"audioType", bplist::Value::makeString("default")},
                {"outputLatencyMicros", bplist::Value::makeBool(false)}
            })
        })},
        {"audioFormats", bplist::Value::makeArray({
            bplist::Value::makeDict({
                {"type", bplist::Value::makeInt(100)},
                {"audioInputFormats", bplist::Value::makeInt(0x3fffffc)},
                {"audioOutputFormats", bplist::Value::makeInt(0x3fffffc)}
            }),
            bplist::Value::makeDict({
                {"type", bplist::Value::makeInt(101)},
                {"audioInputFormats", bplist::Value::makeInt(0x3fffffc)},
                {"audioOutputFormats", bplist::Value::makeInt(0x3fffffc)}
            })
        })},
        {"displays", bplist::Value::makeArray({
            bplist::Value::makeDict({
                {"uuid", bplist::Value::makeString("e0ff8a27-6738-3d56-8a16-cc53aacee925")},
                {"widthPhysical", bplist::Value::makeInt(0)},
                {"heightPhysical", bplist::Value::makeInt(0)},
                {"width", bplist::Value::makeInt(1920)},
                {"height", bplist::Value::makeInt(1080)},
                {"widthPixels", bplist::Value::makeInt(1920)},
                {"heightPixels", bplist::Value::makeInt(1080)},
                {"rotation", bplist::Value::makeBool(false)},
                {"refreshRate", bplist::Value::makeReal(1.0 / 60.0)},
                {"maxFPS", bplist::Value::makeInt(60)},
                {"overscanned", bplist::Value::makeBool(false)},
                {"features", bplist::Value::makeInt(14)}
            })
        })}
    });
    return bplist::serialize(root);
}

std::string AirPlayServer::buildServerInfoPlist() const {
    std::ostringstream oss;
    oss << "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        << "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
        << "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
        << "<plist version=\"1.0\">\n<dict>\n"
        << "  <key>deviceid</key><string>" << deviceId_ << "</string>\n"
        << "  <key>features</key><integer>639</integer>\n"
        << "  <key>macAddress</key><string>" << deviceId_ << "</string>\n"
        << "  <key>model</key><string>AppleTV3,2</string>\n"
        << "  <key>osBuildVersion</key><string>12B435</string>\n"
        << "  <key>protovers</key><string>1.0</string>\n"
        << "  <key>srcvers</key><string>220.68</string>\n"
        << "  <key>vv</key><integer>2</integer>\n"
        << "</dict>\n</plist>\n";
    return oss.str();
}

std::string AirPlayServer::buildPlaybackInfoPlist() {
    std::lock_guard<std::mutex> lock(stateMutex_);
    std::ostringstream oss;
    oss << "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        << "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
        << "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
        << "<plist version=\"1.0\">\n<dict>\n"
        << "  <key>duration</key><real>" << durationSeconds_ << "</real>\n"
        << "  <key>position</key><real>" << positionSeconds_ << "</real>\n"
        << "  <key>rate</key><real>" << (isPlaying_ ? 1.0 : 0.0) << "</real>\n"
        << "  <key>readyToPlay</key><true/>\n"
        << "  <key>playbackBufferEmpty</key><false/>\n"
        << "  <key>playbackLikelyToKeepUp</key><true/>\n"
        << "</dict>\n</plist>\n";
    return oss.str();
}

void AirPlayServer::sendHttpResponse(
    int fd,
    const std::string& protocolVersion,
    const std::string& cseq,
    int statusCode,
    const std::string& statusText,
    const std::string& contentType,
    const std::string& body,
    const std::string& extraHeaders
) {
    std::ostringstream oss;
    oss << protocolVersion << " " << statusCode << " " << statusText << "\r\n";
    if (protocolVersion.rfind("RTSP/", 0) == 0) {
        oss << "Server: AirTunes/220.68\r\n";
    }
    if (!cseq.empty()) {
        oss << "CSeq: " << cseq << "\r\n";
    }
    if (!contentType.empty()) {
        oss << "Content-Type: " << contentType << "\r\n";
    }
    if (!body.empty() || !contentType.empty()) {
        oss << "Content-Length: " << body.size() << "\r\n";
    }
    oss << extraHeaders << "\r\n" << body;
    std::string resp = oss.str();
    send(fd, resp.data(), resp.size(), 0);
}
