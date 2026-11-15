(function () {
  var PORT = 8080;
  var RECONNECT_DELAY_MS = 1000;
  var REPORT_INTERVAL_MS = 2000;
  var STATS_INTERVAL_MS = 500;
  var STORAGE_KEY = 'thorHost';
  var VIDEO_ELEMENT_ID = 'thor-video';
  var FRAME_RATE = 60;
  var STATE_READY = 3;
  var BACK_KEY_CODE = 10009;
  var KEYS_REMEMBERED = 8;
  var RING_BYTES = 16 * 1024 * 1024;
  var CONNECT_TIMEOUT_MS = 3000;
  var STALL_TIMEOUT_MS = 4000;
  var WATCHDOG_INTERVAL_MS = 1000;
  var KEY_REQUEST_COOLDOWN_MS = 1000;
  var REJECT_STREAK_FOR_KEY = 3;
  var APPEND_ERROR_DETAIL_BASE = 500;
  var PLAYER_FAILED_RETRY_MS = 3000;
  var PLAYER_STUCK_RETRY_MS = 8000;
  var STATE_ATTACHING = 1;
  var STATE_OPENING = 2;
  var STATE_FAILED = 4;
  var KEY_FRAME_REQUEST = '{"keyframe":true}';

  var statusView = document.getElementById('status');
  var statsView = document.getElementById('stats');

  var assembler = ThorAppReceiver.createFrameAssembler();
  var clockSync = ThorLive.createClockSync();
  var arrival = ThorLive.createLatencyWindow();
  var status = {
    state: 0, detail: 0, capabilities: 0, size: null, frames: 0, appended: 0, rejected: 0, lastResult: 0,
    kbps: 0, host: null, arrival: null, browser: ThorLive.describeBrowser(navigator.userAgent)
  };
  status.platform = describePlatform();
  status.platform.apiPatch = ThorAppReceiver.fillMissingWasmPlayerApi(window.tizentvwasm);
  var bytesThisSecond = 0;
  var socket = null;
  var hostIndex = 0;
  var ring = ThorAppReceiver.createPacketRing(RING_BYTES);
  var ringPointer = 0;
  var lastVideoPts = null;
  var showStats = false;
  var reconnectAfterReady = false;
  var workingHost = null;
  var announcedAudio = null;
  var playerAudio = null;
  var lastMessageAt = 0;
  var lastKeyRequestAt = 0;
  var rejectStreak = 0;
  var stateSince = performance.now();
  var video = document.getElementById(VIDEO_ELEMENT_ID);

  function describePlatform() {
    var wasm = typeof window.tizentvwasm;
    var details = {
      userAgent: navigator.userAgent,
      webAssembly: typeof window.WebAssembly,
      tizentvwasm: wasm,
      emss: wasm === 'object' ? typeof window.tizentvwasm.ElementaryMediaStreamSource : 'n/a',
      apis: []
    };
    try {
      if (wasm === 'object' && window.tizentvwasm.availableApis) {
        details.apis = window.tizentvwasm.availableApis.map(function (api) {
          return api.name + '@' + (api.apiLevels || []).join(',');
        });
      }
    } catch (error) {
      details.apis = ['erro'];
    }
    try {
      details.tizenVersion = tizen.systeminfo.getCapability('http://tizen.org/feature/platform.version');
    } catch (error) {
      details.tizenVersion = '?';
    }
    return details;
  }

  function setStatus(text) {
    statusView.textContent = text;
    statusView.style.display = text ? 'flex' : 'none';
  }

  function gatewayAddress() {
    try {
      if (window.webapis && webapis.network && typeof webapis.network.getGateway === 'function') {
        return webapis.network.getGateway();
      }
    } catch (error) {
      return null;
    }
    return null;
  }

  function savedHost() {
    try {
      return window.localStorage.getItem(STORAGE_KEY);
    } catch (error) {
      return null;
    }
  }

  function rememberHost(host) {
    try {
      window.localStorage.setItem(STORAGE_KEY, host);
    } catch (error) {
      return;
    }
  }

  function nextHost() {
    if (workingHost) {
      return workingHost;
    }
    var hosts = ThorAppReceiver.candidateHosts(gatewayAddress(), savedHost());
    if (hosts.length === 0) {
      return null;
    }
    var host = hosts[hostIndex % hosts.length];
    hostIndex += 1;
    return host;
  }

  function scheduleReconnect() {
    setTimeout(connect, RECONNECT_DELAY_MS);
  }

  function connect() {
    var host = nextHost();
    if (!host) {
      setStatus('Conecte a TV no hotspot do Thor');
      scheduleReconnect();
      return;
    }
    if (status.state !== STATE_READY) {
      setStatus('Procurando o Thor em ' + host + '...');
    }
    var opened;
    try {
      opened = new WebSocket('ws://' + host + ':' + PORT + '/ws?audio=pcm');
    } catch (error) {
      scheduleReconnect();
      return;
    }
    opened.binaryType = 'arraybuffer';
    socket = opened;
    var wasOpened = false;
    var connectTimer = setTimeout(function () {
      if (!wasOpened) {
        workingHost = null;
        abandonSocket(opened);
      }
    }, CONNECT_TIMEOUT_MS);
    opened.onopen = function () {
      clearTimeout(connectTimer);
      lastMessageAt = performance.now();
      rejectStreak = 0;
      wasOpened = true;
      workingHost = host;
      status.host = host;
      rememberHost(host);
      assembler.reconnected();
      announcedAudio = null;
      sendClockSync();
    };
    opened.onmessage = function (event) {
      lastMessageAt = performance.now();
      if (typeof event.data === 'string') {
        applyControl(event.data);
      } else {
        handleBinary(new Uint8Array(event.data));
      }
    };
    opened.onclose = function () {
      clearTimeout(connectTimer);
      if (!wasOpened) {
        workingHost = null;
      }
      if (socket === opened) {
        socket = null;
        scheduleReconnect();
      }
    };
    opened.onerror = function () {
      opened.close();
    };
  }

  function abandonSocket(target) {
    target.onopen = null;
    target.onmessage = null;
    target.onclose = null;
    target.onerror = null;
    try {
      target.close();
    } catch (error) {
      status.closeError = String(error && error.message ? error.message : error);
    }
    if (socket === target) {
      socket = null;
      status.reconnects = (status.reconnects || 0) + 1;
      scheduleReconnect();
    }
  }

  function requestKeyFrame() {
    var now = performance.now();
    if (now - lastKeyRequestAt < KEY_REQUEST_COOLDOWN_MS) {
      return;
    }
    lastKeyRequestAt = now;
    assembler.awaitKeyFrame();
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(KEY_FRAME_REQUEST);
      status.keyRequests = (status.keyRequests || 0) + 1;
    }
  }

  function noteAppendResult(result) {
    if (result === 0) {
      rejectStreak = 0;
      return;
    }
    rejectStreak += 1;
    if (rejectStreak >= REJECT_STREAK_FOR_KEY) {
      requestKeyFrame();
    }
  }

  function playerNeedsRestart(now) {
    var elapsed = now - stateSince;
    if (status.state === STATE_FAILED) {
      return elapsed > PLAYER_FAILED_RETRY_MS;
    }
    if (status.state === STATE_ATTACHING || status.state === STATE_OPENING) {
      return elapsed > PLAYER_STUCK_RETRY_MS;
    }
    return false;
  }

  function watchdog() {
    var now = performance.now();
    if (socket && socket.readyState === WebSocket.OPEN && now - lastMessageAt > STALL_TIMEOUT_MS) {
      status.stalls = (status.stalls || 0) + 1;
      abandonSocket(socket);
    }
    var config = assembler.current();
    if (config && playerNeedsRestart(now)) {
      stateSince = now;
      status.playerRestarts = (status.playerRestarts || 0) + 1;
      startPlayer(config);
    }
  }

  function applyControl(text) {
    var control = ThorLive.parseControl(text);
    if (!control) {
      return;
    }
    if (control.sync !== undefined) {
      clockSync.accept(control.sync, control.thorMicros, performance.now());
    }
    if (control.showStats !== undefined) {
      showStats = control.showStats;
      statsView.style.display = showStats ? 'block' : 'none';
    }
  }

  function handleBinary(bytes) {
    bytesThisSecond += bytes.length;
    var message = ThorProtocol.parseMessage(bytes);
    if (message.type === ThorProtocol.TYPE_AUDIO_CONFIG) {
      announcedAudio = ThorAppReceiver.usableAudio(message);
      return;
    }
    if (message.type === ThorProtocol.TYPE_AUDIO) {
      appendAudio(message);
      return;
    }
    if (message.type === ThorProtocol.TYPE_CONFIG) {
      var update = assembler.onConfig(message);
      var audioChanged = !ThorAppReceiver.sameAudio(announcedAudio, playerAudio);
      if (update && (update.changed || audioChanged || status.state === 0 || status.state === 4)) {
        startPlayer(update.config);
      }
      return;
    }
    var thorNow = clockSync.thorNowMs(performance.now());
    if (thorNow !== null) {
      arrival.record(thorNow - message.ptsMicros / 1000);
    }
    var frame = assembler.onFrame(message);
    if (!frame) {
      return;
    }
    status.frames += 1;
    appendFrame(frame);
  }

  function copyToRing(bytes) {
    var offset = ring.place(bytes.length);
    if (offset < 0) {
      return 0;
    }
    var pointer = ringPointer + offset;
    Module.HEAPU8.set(bytes, pointer);
    return pointer;
  }

  function appendFrame(frame) {
    if (status.state !== STATE_READY) {
      return;
    }
    var pointer = copyToRing(frame.bytes);
    if (!pointer) {
      status.rejected += 1;
      status.tooBig = (status.tooBig || 0) + 1;
      requestKeyFrame();
      return;
    }
    var result = Module._thor_append(pointer, frame.bytes.length, frame.ptsSeconds, frame.isKey ? 1 : 0);
    status.lastResult = result;
    noteAppendResult(result);
    lastVideoPts = frame.ptsSeconds;
    if (frame.isKey) {
      status.keyFrames = (status.keyFrames || 0) + 1;
      status.lastKeyResult = result;
      status.lastKeyBytes = frame.bytes.length;
    }
    if (result === 0) {
      status.appended += 1;
      setStatus('');
    } else {
      status.rejected += 1;
    }
  }

  function appendAudio(message) {
    if (status.state !== STATE_READY || !playerAudio) {
      return;
    }
    var packet = assembler.onAudio(message);
    if (!packet) {
      return;
    }
    var pointer = copyToRing(packet.bytes);
    if (!pointer) {
      status.audioRejected = (status.audioRejected || 0) + 1;
      return;
    }
    var result = Module._thor_append_audio(pointer, packet.bytes.length, packet.ptsSeconds);
    if (result === 0) {
      status.audioAppended = (status.audioAppended || 0) + 1;
    } else {
      status.audioRejected = (status.audioRejected || 0) + 1;
      status.lastAudioResult = result;
    }
  }

  function startPlayer(config) {
    status.size = config.width + 'x' + config.height;
    if (!ThorAppReceiver.hasWasmPlayer(status.capabilities)) {
      setStatus('Esta TV nao tem o WASM Player');
      return;
    }
    var mime = 'video/mp4; codecs="' + config.codec + '"';
    var audio = announcedAudio;
    assembler.restartTimeline();
    try {
      Module.ccall('thor_start', 'number',
        ['string', 'string', 'number', 'number', 'number', 'number', 'number'],
        [VIDEO_ELEMENT_ID, mime, config.width, config.height, FRAME_RATE,
          audio ? audio.sampleRate : 0, audio ? audio.channels : 0]);
      playerAudio = audio;
      status.audio = audio ? audio.sampleRate + ' Hz ' + audio.channels + 'ch' : null;
      video.muted = !audio;
      reconnectAfterReady = true;
    } catch (error) {
      onPlayerState(4, -1);
    }
  }

  function onPlayerState(state, detail) {
    var changed = state !== status.state;
    if (changed) {
      stateSince = performance.now();
    }
    status.state = state;
    status.detail = detail;
    if (state === STATE_READY) {
      if (reconnectAfterReady && socket) {
        reconnectAfterReady = false;
        socket.close();
      } else if (changed || detail >= APPEND_ERROR_DETAIL_BASE) {
        requestKeyFrame();
      }
    }
    if (state === 4) {
      setStatus('O player da TV falhou (' + detail + ')');
    }
  }

  function sendClockSync() {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(clockSync.request(performance.now()));
    }
  }

  function readGamepads() {
    try {
      return ThorAppReceiver.describeGamepads(navigator.getGamepads ? navigator.getGamepads() : null);
    } catch (error) {
      return [{ error: String(error && error.message ? error.message : error) }];
    }
  }

  function rememberKey(event) {
    status.lastKeys = (status.lastKeys || []).concat([event.keyCode]).slice(-KEYS_REMEMBERED);
  }

  function readPlayback() {
    var quality = typeof video.getVideoPlaybackQuality === 'function' ? video.getVideoPlaybackQuality() : null;
    return {
      lagMs: ThorAppReceiver.playbackLag(lastVideoPts, video.currentTime),
      decoded: typeof video.webkitDecodedFrameCount === 'number' ? video.webkitDecodedFrameCount : null,
      dropped: quality ? quality.droppedVideoFrames : (typeof video.webkitDroppedFrameCount === 'number' ? video.webkitDroppedFrameCount : null),
      ringWraps: ring.wraps()
    };
  }

  function sendReport() {
    status.gamepads = readGamepads();
    status.playback = readPlayback();
    status.arrival = arrival.summary();
    if (!socket || socket.readyState !== WebSocket.OPEN) {
      return;
    }
    sendClockSync();
    socket.send(ThorAppReceiver.buildReport(status));
  }

  function renderStats() {
    if (!showStats) {
      return;
    }
    status.arrival = arrival.summary();
    statsView.textContent = ThorAppReceiver.buildReport(status).split('\n')[0].split(' | ').join('\n');
  }

  function exitApp() {
    try {
      tizen.application.getCurrentApplication().exit();
    } catch (error) {
      window.close();
    }
  }

  window.addEventListener('gamepadconnected', function (event) {
    status.gamepadEvents = (status.gamepadEvents || 0) + 1;
    status.lastGamepad = String(event.gamepad && event.gamepad.id).slice(0, 80);
  });

  document.addEventListener('keydown', function (event) {
    rememberKey(event);
    if (event.keyCode === BACK_KEY_CODE) {
      exitApp();
    }
  });

  setInterval(function () {
    status.kbps = bytesThisSecond * 8 / 1000;
    bytesThisSecond = 0;
  }, 1000);
  setInterval(sendReport, REPORT_INTERVAL_MS);
  setInterval(watchdog, WATCHDOG_INTERVAL_MS);
  setInterval(renderStats, STATS_INTERVAL_MS);

  window.Module = {
    onPlayerState: onPlayerState,
    onRuntimeInitialized: function () {
      try {
        status.capabilities = Module._thor_capabilities();
      } catch (error) {
        status.capabilities = 0;
      }
      if (!ThorAppReceiver.hasWasmPlayer(status.capabilities)) {
        setStatus('Esta TV nao tem o WASM Player');
      }
      ringPointer = Module._malloc(RING_BYTES);
      if (!ringPointer) {
        setStatus('Sem memoria para o video');
        return;
      }
      connect();
    }
  };

  setStatus('Iniciando...');
})();
