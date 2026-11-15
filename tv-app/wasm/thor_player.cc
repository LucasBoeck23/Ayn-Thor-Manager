#include <emscripten.h>

#include <chrono>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>

#include "samsung/html/html_media_element.h"
#include "samsung/html/html_media_element_listener.h"
#include "samsung/wasm/elementary_media_packet.h"
#include "samsung/wasm/elementary_media_stream_source.h"
#include "samsung/wasm/elementary_media_stream_source_listener.h"
#include "samsung/wasm/elementary_media_track.h"
#include "samsung/wasm/elementary_media_track_listener.h"
#include "samsung/wasm/elementary_audio_track_config.h"
#include "samsung/wasm/elementary_video_track_config.h"
#include "samsung/wasm/emss_version_info.h"

namespace {

using samsung::html::HTMLMediaElement;
using samsung::html::HTMLMediaElementListener;
using samsung::wasm::ChannelLayout;
using samsung::wasm::ElementaryAudioTrackConfig;
using samsung::wasm::ElementaryMediaPacket;
using samsung::wasm::ElementaryMediaStreamSource;
using samsung::wasm::ElementaryMediaStreamSourceListener;
using samsung::wasm::ElementaryMediaTrack;
using samsung::wasm::ElementaryMediaTrackListener;
using samsung::wasm::ElementaryVideoTrackConfig;
using samsung::wasm::EmssVersionInfo;
using samsung::wasm::OperationResult;
using samsung::wasm::SampleFormat;
using samsung::wasm::Seconds;
using samsung::wasm::SessionId;

constexpr int kCapabilityEmss = 1;
constexpr int kCapabilityUltraLowLatency = 2;
constexpr int kCapabilityDecodingMode = 4;
constexpr int kCapabilityLegacyEmss = 8;

constexpr int kStateIdle = 0;
constexpr int kStateAttaching = 1;
constexpr int kStateOpening = 2;
constexpr int kStateReady = 3;
constexpr int kStateFailed = 4;

constexpr size_t kBytesPerSample = 2;
constexpr int kAudioNotOpen = -3;
constexpr int kAudioOutOfOrder = -4;
constexpr char kPcmMimeType[] = "audio/webm; codecs=\"pcm\"";

void NotifyState(int state, int detail) {
  EM_ASM({
    if (Module.onPlayerState) {
      Module.onPlayerState($0, $1);
    }
  }, state, detail);
}

class AudioTrackState final : public ElementaryMediaTrackListener {
 public:
  bool is_open() const { return open_; }
  SessionId session_id() const { return session_id_; }

  void OnTrackOpen() override { open_ = true; }

  void OnTrackClosed(ElementaryMediaTrack::CloseReason) override { open_ = false; }

  void OnSessionIdChanged(SessionId session_id) override { session_id_ = session_id; }

 private:
  bool open_ = false;
  SessionId session_id_ = 0;
};

class Player final : public ElementaryMediaStreamSourceListener,
                     public ElementaryMediaTrackListener,
                     public HTMLMediaElementListener {
 public:
  Player(std::string element_id,
         std::string mime_type,
         uint32_t width,
         uint32_t height,
         uint32_t frame_rate,
         uint32_t audio_rate,
         uint32_t audio_channels)
      : element_(element_id.c_str()),
        source_(ElementaryMediaStreamSource::LatencyMode::kUltraLow,
                ElementaryMediaStreamSource::RenderingMode::kMediaElement),
        mime_type_(std::move(mime_type)),
        width_(width),
        height_(height),
        frame_rate_(frame_rate == 0 ? 30 : frame_rate),
        frame_duration_(1.0 / static_cast<double>(frame_rate_)),
        audio_rate_(audio_rate),
        audio_channels_(audio_channels) {}

  Player(const Player&) = delete;
  Player& operator=(const Player&) = delete;

  bool Start() {
    if (!element_.IsValid() || !source_.IsValid()) {
      Fail(1);
      return false;
    }
    element_.SetListener(this);
    source_.SetListener(this);
    state_ = kStateAttaching;
    NotifyState(state_, 0);
    auto attached = element_.SetSrc(&source_);
    if (!attached) {
      Fail(static_cast<int>(attached.operation_result));
      return false;
    }
    return true;
  }

  int Append(const uint8_t* data, size_t size, double pts_seconds, bool is_key) {
    if (state_ != kStateReady) {
      return -1;
    }
    if (waiting_for_key_ && !is_key) {
      return -2;
    }
    Seconds pts(pts_seconds);
    if (has_last_pts_ && pts <= last_pts_) {
      pts = last_pts_ + Seconds(0.001);
    }
    ElementaryMediaPacket packet{
        pts,
        pts,
        frame_duration_,
        is_key,
        size,
        data,
        width_,
        height_,
        frame_rate_,
        1,
        session_id_,
    };
    auto appended = track_.AppendPacketAsync(packet);
    if (!appended) {
      waiting_for_key_ = true;
      return static_cast<int>(appended.operation_result);
    }
    waiting_for_key_ = false;
    last_pts_ = pts;
    has_last_pts_ = true;
    return 0;
  }

  int AppendAudio(const uint8_t* data, size_t size, double pts_seconds) {
    if (state_ != kStateReady || !audio_added_ || !audio_state_.is_open()) {
      return kAudioNotOpen;
    }
    Seconds pts(pts_seconds);
    if (has_last_audio_pts_ && pts <= last_audio_pts_) {
      return kAudioOutOfOrder;
    }
    const double samples = static_cast<double>(size) / (kBytesPerSample * audio_channels_);
    ElementaryMediaPacket packet{
        pts,
        pts,
        Seconds(samples / static_cast<double>(audio_rate_)),
        true,
        size,
        data,
        0,
        0,
        0,
        1,
        audio_state_.session_id(),
    };
    auto appended = audio_track_.AppendPacketAsync(packet);
    if (!appended) {
      return static_cast<int>(appended.operation_result);
    }
    last_audio_pts_ = pts;
    has_last_audio_pts_ = true;
    return 0;
  }

  void OnSourceClosed() override {
    if (state_ != kStateAttaching || track_added_) {
      return;
    }
    AddAudioTrack();
    ElementaryVideoTrackConfig config{mime_type_, {}, width_, height_, frame_rate_, 1};
    auto added = source_.AddTrack(config);
    if (!added) {
      Fail(100 + static_cast<int>(added.operation_result));
      return;
    }
    track_ = std::move(*added);
    track_.SetListener(this);
    track_added_ = true;
    state_ = kStateOpening;
    NotifyState(state_, 0);
    auto opened = source_.Open([](OperationResult) {});
    if (!opened) {
      Fail(200 + static_cast<int>(opened.operation_result));
    }
  }

  void OnSourceOpenPending() override {
    element_.Play([](OperationResult result) {
      if (result != OperationResult::kSuccess) {
        NotifyState(kStateFailed, 300 + static_cast<int>(result));
      }
    });
  }

  void OnTrackOpen() override {
    state_ = kStateReady;
    waiting_for_key_ = true;
    NotifyState(state_, 0);
  }

  void OnTrackClosed(ElementaryMediaTrack::CloseReason reason) override {
    if (state_ == kStateReady) {
      state_ = kStateOpening;
      NotifyState(state_, 400 + static_cast<int>(reason));
    }
  }

  void OnSessionIdChanged(SessionId session_id) override { session_id_ = session_id; }

  void OnAppendError(OperationResult result) override {
    waiting_for_key_ = true;
    NotifyState(state_, 500 + static_cast<int>(result));
  }

  void OnPipelineError(samsung::wasm::MediaPipelineError error, const char*) override {
    Fail(600 + static_cast<int>(error));
  }

 private:
  void AddAudioTrack() {
    if (audio_rate_ == 0 || audio_channels_ == 0 || audio_added_) {
      return;
    }
    const ChannelLayout layout = audio_channels_ == 1 ? ChannelLayout::kMono : ChannelLayout::kStereo;
    ElementaryAudioTrackConfig config{kPcmMimeType, {}, SampleFormat::kS16, layout, audio_rate_};
    auto added = source_.AddTrack(config);
    if (!added) {
      NotifyState(state_, 700 + static_cast<int>(added.operation_result));
      return;
    }
    audio_track_ = std::move(*added);
    audio_track_.SetListener(&audio_state_);
    audio_added_ = true;
  }

  void Fail(int detail) {
    state_ = kStateFailed;
    NotifyState(state_, detail);
  }

  HTMLMediaElement element_;
  ElementaryMediaStreamSource source_;
  ElementaryMediaTrack track_;
  std::string mime_type_;
  uint32_t width_;
  uint32_t height_;
  uint32_t frame_rate_;
  Seconds frame_duration_;
  SessionId session_id_ = 0;
  Seconds last_pts_{0};
  bool has_last_pts_ = false;
  bool track_added_ = false;
  bool waiting_for_key_ = true;
  int state_ = kStateIdle;
  uint32_t audio_rate_;
  uint32_t audio_channels_;
  AudioTrackState audio_state_;
  ElementaryMediaTrack audio_track_;
  bool audio_added_ = false;
  Seconds last_audio_pts_{0};
  bool has_last_audio_pts_ = false;
};

std::unique_ptr<Player> g_player;

}  // namespace

extern "C" {

EMSCRIPTEN_KEEPALIVE int thor_capabilities() {
  const EmssVersionInfo info = EmssVersionInfo::Create();
  int flags = 0;
  if (info.has_emss) flags |= kCapabilityEmss;
  if (info.has_ultra_low_latency) flags |= kCapabilityUltraLowLatency;
  if (info.has_decoding_mode) flags |= kCapabilityDecodingMode;
  if (info.has_legacy_emss) flags |= kCapabilityLegacyEmss;
  return flags;
}

EMSCRIPTEN_KEEPALIVE int thor_start(const char* element_id,
                                    const char* mime_type,
                                    int width,
                                    int height,
                                    int frame_rate,
                                    int audio_rate,
                                    int audio_channels) {
  g_player.reset();
  g_player = std::make_unique<Player>(element_id, mime_type, static_cast<uint32_t>(width),
                                      static_cast<uint32_t>(height),
                                      static_cast<uint32_t>(frame_rate),
                                      static_cast<uint32_t>(audio_rate < 0 ? 0 : audio_rate),
                                      static_cast<uint32_t>(audio_channels < 0 ? 0 : audio_channels));
  return g_player->Start() ? 0 : -1;
}

EMSCRIPTEN_KEEPALIVE int thor_append_audio(const uint8_t* data, int size, double pts_seconds) {
  if (!g_player || size <= 0) {
    return -1;
  }
  return g_player->AppendAudio(data, static_cast<size_t>(size), pts_seconds);
}

EMSCRIPTEN_KEEPALIVE int thor_append(const uint8_t* data, int size, double pts_seconds, int is_key) {
  if (!g_player || size <= 0) {
    return -1;
  }
  return g_player->Append(data, static_cast<size_t>(size), pts_seconds, is_key != 0);
}

EMSCRIPTEN_KEEPALIVE void thor_stop() { g_player.reset(); }

}
