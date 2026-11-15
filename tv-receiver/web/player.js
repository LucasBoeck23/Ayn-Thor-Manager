(function () {
  var RECONNECT_DELAY_MS = 1000;
  var LIVE_INTERVAL_MS = 100;
  var STATS_INTERVAL_MS = 500;

  var video = document.getElementById('video');
  var waiting = document.getElementById('waiting');
  var stats = document.getElementById('stats');

  var REPORT_INTERVAL_MS = 2000;

  var session = null;
  var mode = 'mse';
  var rtc = null;
  var rtcStats = null;
  var fallbackReason = null;
  var showStats = new URLSearchParams(window.location.search).has('stats');
  var counters = {
    bytes: 0, bytesPerSecond: 0, lag: 0, target: 0, rate: 1, seeks: 0, stalls: 0, tvDrops: 0,
    gapJumps: 0, ranges: 0, codec: '-'
  };
  var clockSync = ThorLive.createClockSync();
  var latencyTarget = ThorLive.createLatencyTarget();
  var playbackMeter = ThorLive.createPlaybackMeter();
  var arrival = ThorLive.createLatencyWindow();

  function recordArrival(ptsMicros) {
    var thorNow = clockSync.thorNowMs(performance.now());
    if (thorNow !== null) {
      arrival.record(thorNow - ptsMicros / 1000);
    }
  }

  function sendClockSync(socket) {
    if (socket.readyState !== WebSocket.OPEN) {
      return;
    }
    try {
      socket.send(clockSync.request(performance.now()));
    } catch (error) {
      return;
    }
  }

  var playback = { playedBefore: false, waitingSince: null, lastSeekMs: -Infinity };

  video.addEventListener('waiting', function () {
    counters.stalls += 1;
    playback.waitingSince = performance.now();
  });

  video.addEventListener('playing', function () {
    var now = performance.now();
    if (playback.waitingSince !== null) {
      var stallMs = now - playback.waitingSince;
      if (ThorLive.isJitterStall(stallMs, now - playback.lastSeekMs, playback.playedBefore)) {
        latencyTarget.onStall(now);
      }
    }
    playback.waitingSince = null;
    playback.playedBefore = true;
  });

  var SOUND_CHECK_MS = 300;
  var soundHint = document.getElementById('sound');
  var sound = { wanted: false, blocked: false };

  function setSoundHint(visible) {
    soundHint.style.display = visible ? 'flex' : 'none';
  }

  function soundWasBlocked() {
    sound.blocked = true;
    video.muted = true;
    startPlayback();
    setSoundHint(true);
  }

  function unmuteWhenPlaying() {
    if (!sound.wanted || sound.blocked || !video.muted || video.paused) {
      return;
    }
    video.muted = false;
    var playing = video.play();
    if (playing && typeof playing.catch === 'function') {
      playing.catch(soundWasBlocked);
    }
    setTimeout(function () {
      if (sound.wanted && !video.muted && video.paused) {
        soundWasBlocked();
      }
    }, SOUND_CHECK_MS);
  }

  function wantSound() {
    sound.wanted = true;
    unmuteWhenPlaying();
  }

  function dropSound() {
    sound.wanted = false;
    sound.blocked = false;
    video.muted = true;
    setSoundHint(false);
  }

  function unmuteByUser() {
    if (!sound.wanted) {
      return;
    }
    sound.blocked = false;
    video.muted = false;
    setSoundHint(false);
    startPlayback();
  }

  video.addEventListener('playing', unmuteWhenPlaying);
  document.addEventListener('keydown', unmuteByUser);
  document.addEventListener('click', unmuteByUser);

  function setStatsVisible(visible) {
    showStats = visible;
    stats.style.display = showStats ? 'block' : 'none';
    renderStats();
  }

  var knownPageVersion = null;

  function reloadWhenThorWasUpdated(version) {
    if (knownPageVersion === null) {
      knownPageVersion = version;
      return;
    }
    if (version !== knownPageVersion) {
      window.location.reload();
    }
  }

  function applyControl(text) {
    var control = ThorLive.parseControl(text);
    if (!control) {
      return;
    }
    if (control.pageVersion !== undefined) {
      reloadWhenThorWasUpdated(control.pageVersion);
    }
    if (control.sync !== undefined) {
      clockSync.accept(control.sync, control.thorMicros, performance.now());
    }
    if (control.showStats !== undefined) {
      setStatsVisible(control.showStats);
    }
  }

  function resolveEndpoint() {
    return 'ws://' + window.location.host + '/ws';
  }

  function setWaiting(isWaiting) {
    waiting.style.display = isWaiting ? 'flex' : 'none';
  }

  function scheduleReconnect() {
    setTimeout(connect, RECONNECT_DELAY_MS);
  }

  function connect() {
    closeSession();
    setWaiting(true);
    var socket;
    try {
      socket = new WebSocket(resolveEndpoint());
    } catch (error) {
      scheduleReconnect();
      return;
    }
    socket.binaryType = 'arraybuffer';
    session = createSession(socket);
    socket.onmessage = session.onMessage;
    socket.onopen = function () {
      sendClockSync(socket);
    };
    socket.onclose = function () {
      if (session && session.socket === socket) {
        closeSession();
        scheduleReconnect();
      }
    };
    socket.onerror = function () {
      socket.close();
    };
  }

  function closeSession() {
    if (!session) {
      return;
    }
    var finished = session;
    session = null;
    finished.dispose();
  }

  function toPairs(ranges) {
    var pairs = [];
    for (var index = 0; index < ranges.length; index++) {
      pairs.push([ranges.start(index), ranges.end(index)]);
    }
    return pairs;
  }

  function startPlayback() {
    var playing = video.play();
    if (playing && typeof playing.catch === 'function') {
      playing.catch(function () {});
    }
  }

  function createSession(socket) {
    var muxer = ThorMp4.createMuxer();
    var mediaSource = null;
    var sourceBuffer = null;
    var pendingInit = null;
    var pendingFrames = [];
    var keyTimes = [];
    var liveTimer = null;
    var objectUrl = null;

    function append(data) {
      try {
        sourceBuffer.appendBuffer(data);
      } catch (error) {
        socket.close();
      }
    }

    function takePendingFragments() {
      var trimmed = ThorLive.dropStaleFrames(pendingFrames);
      counters.tvDrops += trimmed.dropped;
      pendingFrames = [];
      var fragments = [];
      trimmed.kept.forEach(function (frame) {
        var output = muxer.handle(frame.message);
        if (!output) {
          return;
        }
        if (output.isKey) {
          keyTimes.push(output.seconds);
        }
        fragments.push(output.data);
      });
      return fragments;
    }

    function pump() {
      if (!sourceBuffer || sourceBuffer.updating) {
        return;
      }
      if (pendingInit) {
        var init = pendingInit;
        pendingInit = null;
        append(init);
        return;
      }
      if (pendingFrames.length === 0) {
        return;
      }
      var fragments = takePendingFragments();
      if (fragments.length > 0) {
        append(ThorLive.concatBytes(fragments));
      }
    }

    function openMediaSource(output) {
      pendingInit = output.data;
      pendingFrames = [];
      keyTimes = [];
      sourceBuffer = null;
      clearInterval(liveTimer);
      mediaSource = new MediaSource();
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
      objectUrl = URL.createObjectURL(mediaSource);
      video.src = objectUrl;
      video.playbackRate = ThorLive.RATE_NORMAL;
      counters.rate = ThorLive.RATE_NORMAL;
      muxer.setSpeed(ThorLive.RATE_NORMAL);
      playback.playedBefore = false;
      playback.waitingSince = null;
      playbackMeter.reset();
      mediaSource.addEventListener('sourceopen', function () {
        counters.codec = output.codec;
        sourceBuffer = mediaSource.addSourceBuffer('video/mp4; codecs="' + output.codec + '"');
        sourceBuffer.addEventListener('updateend', pump);
        pump();
        liveTimer = setInterval(keepLive, LIVE_INTERVAL_MS);
      });
    }

    function keepLive() {
      if (!sourceBuffer || sourceBuffer.buffered.length === 0) {
        return;
      }
      var ranges = sourceBuffer.buffered;
      var end = ranges.end(ranges.length - 1);
      counters.ranges = ranges.length;
      var gapTarget = ThorLive.gapJumpTarget(toPairs(ranges), video.currentTime);
      if (gapTarget !== null) {
        video.currentTime = gapTarget;
        playback.lastSeekMs = performance.now();
        counters.gapJumps += 1;
      }
      var lag = Math.max(0, end - video.currentTime);
      counters.lag = lag;

      var seekTo = ThorLive.seekTarget(lag, video.currentTime, end, keyTimes);
      if (seekTo !== null) {
        video.currentTime = seekTo;
        playback.lastSeekMs = performance.now();
        counters.seeks += 1;
        playbackMeter.reset();
      } else {
        playbackMeter.record(performance.now(), video.currentTime);
        counters.playback = playbackMeter.speed();
      }

      var target = latencyTarget.current(performance.now());
      counters.target = target;
      var speed = ThorLive.catchUpSpeedFor(lag, target, counters.rate);
      if (speed !== counters.rate) {
        counters.rate = speed;
        muxer.setSpeed(speed);
      }

      trimOld(ranges);
      if (video.paused) {
        startPlayback();
      }
      setWaiting(false);
    }

    function trimOld(ranges) {
      if (sourceBuffer.updating) {
        return;
      }
      var start = ranges.start(0);
      var removeUntil = ThorLive.trimEnd(keyTimes, video.currentTime, start);
      if (removeUntil === null) {
        return;
      }
      sourceBuffer.remove(start, removeUntil);
      keyTimes = ThorLive.keysFrom(keyTimes, removeUntil);
    }

    function onMessage(event) {
      if (typeof event.data === 'string') {
        applyControl(event.data);
        return;
      }
      var bytes = new Uint8Array(event.data);
      counters.bytes += bytes.length;
      var message = ThorProtocol.parseMessage(bytes);
      if (!ThorProtocol.isVideo(message.type)) {
        return;
      }
      if (message.type === ThorProtocol.TYPE_CONFIG) {
        openMediaSource(muxer.handle(message));
        return;
      }
      recordArrival(message.ptsMicros);
      pendingFrames.push({ message: message, isKey: message.type === ThorProtocol.TYPE_KEY });
      pump();
    }

    function dispose() {
      clearInterval(liveTimer);
      socket.onmessage = null;
      socket.onopen = null;
      socket.onclose = null;
      socket.onerror = null;
      try {
        socket.close();
      } catch (error) {
        counters.codec = '-';
      }
      video.removeAttribute('src');
      video.load();
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
      setWaiting(true);
    }

    return { socket: socket, onMessage: onMessage, dispose: dispose };
  }

  function supportsType(type) {
    try {
      return Boolean(window.MediaSource && MediaSource.isTypeSupported(type));
    } catch (error) {
      return false;
    }
  }

  var environment = {
    userAgent: navigator.userAgent,
    secureContext: Boolean(window.isSecureContext),
    h264Baseline: supportsType('video/mp4; codecs="avc1.42E028"'),
    h264High: supportsType('video/mp4; codecs="avc1.64002A"'),
    hevc: supportsType('video/mp4; codecs="hvc1.1.6.L120.90"'),
    webrtc: typeof window.RTCPeerConnection === 'function',
    webcodecs: typeof window.VideoDecoder === 'function',
    screen: window.screen.width + 'x' + window.screen.height
  };

  var yesNo = ThorLive.yesNo;

  var capabilities = [
    ThorLive.describeBrowser(environment.userAgent),
    'H.264 Baseline: ' + yesNo(environment.h264Baseline),
    'H.264 High: ' + yesNo(environment.h264High),
    'HEVC: ' + yesNo(environment.hevc),
    'WebRTC: ' + yesNo(environment.webrtc),
    'WebCodecs: ' + yesNo(environment.webcodecs),
    'tela ' + environment.screen
  ].join('\n');

  function decoderDroppedFrames() {
    if (typeof video.getVideoPlaybackQuality === 'function') {
      return video.getVideoPlaybackQuality().droppedVideoFrames;
    }
    return typeof video.webkitDroppedFrameCount === 'number' ? video.webkitDroppedFrameCount : -1;
  }

  function currentStats() {
    return {
      codec: counters.codec,
      lag: counters.lag,
      target: counters.target,
      rate: counters.rate,
      playback: counters.playback,
      gapJumps: counters.gapJumps,
      ranges: counters.ranges,
      bytesPerSecond: counters.bytesPerSecond,
      seeks: counters.seeks,
      stalls: counters.stalls,
      tvDrops: counters.tvDrops,
      decoderDropped: decoderDroppedFrames(),
      arrival: arrival.summary(),
      roundTrip: clockSync.roundTripMs(),
      mode: mode,
      rtc: rtcStats,
      rtcSummary: mode === 'webrtc' ? ThorRtc.describe(rtcStats) : null,
      fallback: fallbackReason
    };
  }

  function activeSocket() {
    if (mode === 'webrtc') {
      return rtc ? rtc.currentSocket() : null;
    }
    return session ? session.socket : null;
  }

  function sendReport() {
    var socket = activeSocket();
    if (!socket || socket.readyState !== WebSocket.OPEN) {
      return;
    }
    if (mode === 'mse') {
      sendClockSync(socket);
    }
    try {
      socket.send(ThorLive.buildReport(currentStats(), environment));
    } catch (error) {
      return;
    }
  }

  function renderStats() {
    if (!showStats) {
      return;
    }
    if (mode === 'webrtc') {
      stats.textContent = ThorRtc.describe(rtcStats).split(' | ').join('\n') + '\n\n' + capabilities;
      return;
    }
    var roundTrip = clockSync.roundTripMs();
    stats.textContent =
      'codec ' + counters.codec + '\n' +
      ThorLive.describeArrival({ arrival: arrival.summary() }) + '\n' +
      'ida e volta ' + (roundTrip === null ? '?' : Math.round(roundTrip) + ' ms') + '\n' +
      'buffer ' + Math.round(counters.lag * 1000) + ' ms (alvo ' + Math.round(counters.target * 1000) + ')\n' +
      'ritmo ' + counters.rate.toFixed(2) + 'x\n' +
      'reproducao ' + (typeof counters.playback === 'number' ? counters.playback.toFixed(2) + 'x' : '?') + '\n' +
      Math.round(counters.bytesPerSecond * 8 / 1000) + ' kbps\n' +
      'saltos ' + counters.seeks + '\n' +
      'buracos ' + counters.gapJumps + ' (trechos ' + counters.ranges + ')\n' +
      'travadas ' + counters.stalls + '\n' +
      'descartados na TV ' + counters.tvDrops + '\n' +
      'perdidos no decoder ' + decoderDroppedFrames() + '\n' +
      (fallbackReason ? 'webrtc desligado: ' + fallbackReason + '\n' : '') + '\n' +
      capabilities;
  }

  var lastBytes = 0;
  setInterval(function () {
    counters.bytesPerSecond = counters.bytes - lastBytes;
    lastBytes = counters.bytes;
  }, 1000);

  setInterval(renderStats, STATS_INTERVAL_MS);
  setInterval(sendReport, REPORT_INTERVAL_MS);

  function wantsWebRtc() {
    return !new URLSearchParams(window.location.search).has('mse') && ThorRtc.isSupported(window);
  }

  function startWebRtc() {
    mode = 'webrtc';
    setWaiting(true);
    rtc = ThorRtc.run({
      video: video,
      endpoint: 'ws://' + window.location.host + '/rtc',
      setWaiting: setWaiting,
      onControlText: applyControl,
      onAudio: wantSound,
      onStats: function (latest) {
        rtcStats = latest;
      },
      onFallback: function (reason) {
        dropSound();
        fallbackReason = reason;
        rtc = null;
        rtcStats = null;
        mode = 'mse';
        video.srcObject = null;
        connect();
      }
    });
  }

  stats.style.display = showStats ? 'block' : 'none';
  renderStats();
  if (wantsWebRtc()) {
    startWebRtc();
  } else {
    connect();
  }
})();
