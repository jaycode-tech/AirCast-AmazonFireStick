#ifndef AIRCAST_AIRPLAY_LISTENER_HPP
#define AIRCAST_AIRPLAY_LISTENER_HPP

#include <cstdint>
#include <string>
#include <vector>

class AirPlayEventListener {
public:
    virtual ~AirPlayEventListener() = default;
    virtual void onPlayMedia(const std::string& url, double startPositionSeconds) = 0;
    virtual void onShowPhoto(const std::vector<uint8_t>& imageBytes) = 0;
    virtual void onSetRate(double rate) = 0;
    virtual void onSeek(double positionSeconds) = 0;
    virtual void onStop() = 0;
    virtual void onMirrorStart(int width, int height) = 0;
    virtual void onMirrorVideoFrame(const std::vector<uint8_t>& annexBBytes, bool isConfig) = 0;
    virtual void onMirrorStop() = 0;
    virtual void onAudioStart(int compressionType) = 0;
    virtual void onAudioFrame(const std::vector<uint8_t>& frameBytes) = 0;
    virtual void onAudioVolume(double linearGain) = 0;
    virtual void onAudioStop() = 0;
};

#endif // AIRCAST_AIRPLAY_LISTENER_HPP
