#ifndef AIRCAST_AIRPLAY_SERVER_HPP
#define AIRCAST_AIRPLAY_SERVER_HPP

#include "AirPlayListener.hpp"
#include "crypto/aes128_ctr.h"
#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

class AirPlayServer {
public:
    AirPlayServer(
        std::string deviceName,
        std::string deviceId,
        std::string piUuid,
        int port,
        AirPlayEventListener* listener
    );
    ~AirPlayServer();

    bool start();
    void stop();
    void updatePlaybackState(double positionSeconds, double durationSeconds, bool isPlaying);
    std::string getPublicKeyHex() const;

    // Exposed for unit/native testing of protocol parsing
    static bool parsePlayParameters(
        const std::string& contentType,
        const std::string& body,
        std::string& outUrl,
        double& outStartPosition
    );

private:
    void serverLoop();
    void auxPortsLoop();
    void processAudioRtpPacket(const uint8_t* pkt, size_t len);
    void handleMirrorClient(int clientFd);
    void handleClient(int clientFd);
    std::vector<uint8_t> buildTxtAirPlayBytes() const;
    std::vector<uint8_t> buildInfoBinaryPlist(bool txtOnly) const;
    std::string buildServerInfoPlist() const;
    std::string buildPlaybackInfoPlist();
    static void sendHttpResponse(
        int fd,
        const std::string& protocolVersion,
        const std::string& cseq,
        int statusCode,
        const std::string& statusText,
        const std::string& contentType,
        const std::string& body,
        const std::string& extraHeaders = ""
    );

    std::string deviceName_;
    std::string deviceId_;
    std::string piUuid_;
    int port_;
    AirPlayEventListener* listener_;
    int serverFd_{-1};
    int timingUdpFd_{-1};
    int mirrorTcpFd_{-1};
    int audioDataUdpFd_{-1};
    int audioCtrlUdpFd_{-1};
    std::atomic<bool> running_{false};
    std::thread workerThread_;
    std::thread auxThread_;

    std::mutex stateMutex_;
    double positionSeconds_{0.0};
    double durationSeconds_{0.0};
    bool isPlaying_{false};

    uint8_t ed25519Secret_[64]{};
    uint8_t ed25519Public_[32]{};

    std::mutex mirrorCryptoMutex_;
    uint8_t ecdhSecret_[32]{};
    bool hasEcdhSecret_{false};
    uint8_t fpKeyMsg_[164]{};
    bool hasFpKeyMsg_{false};
    uint8_t mirrorBaseAesKey_[16]{};
    bool hasMirrorBaseAesKey_{false};
    aes128_ctr_ctx mirrorCtrCtx_{};
    bool mirrorCtrReady_{false};

    uint8_t audioAesIv_[16]{};
    bool hasAudioAesIv_{false};
    uint16_t audioLastSeq_{0};
    bool audioSeqInit_{false};
    bool audioActive_{false};
};

#endif // AIRCAST_AIRPLAY_SERVER_HPP
