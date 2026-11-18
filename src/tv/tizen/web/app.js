(function () {
  var PORT = 8080;
  var RECONNECT_DELAY_MS = 1000;
  var REPORT_INTERVAL_MS = 2000;
  var STORAGE_KEY = 'thorHost';
  var VIDEO_ELEMENT_ID = 'thor-video';
  var FRAME_RATE = 60;
  var BACK_KEY_CODE = 10009;
  var RING_BYTES = 16 * 1024 * 1024;
  var CONNECT_TIMEOUT_MS = 3000;
  var STALL_TIMEOUT_MS = 4000;
  var WATCHDOG_INTERVAL_MS = 1000;
  var KEY_REQUEST_COOLDOWN_MS = 1000;
  var REJECT_STREAK_FOR_KEY = 3;
  var APPEND_ERROR_DETAIL_BASE = 500;
  var PLAYER_FAILED_RETRY_MS = 3000;
  var PLAYER_STUCK_RETRY_MS = 8000;
  var STATE_IDLE = 0;
  var STATE_ATTACHING = 1;
  var STATE_OPENING = 2;
  var STATE_READY = 3;
  var STATE_FAILED = 4;
  var KEY_FRAME_REQUEST = '{"keyframe":true}';

  var statusView = document.getElementById('status');
  var video = document.getElementById(VIDEO_ELEMENT_ID);
  var NO_AUDIO = ThorAppReceiver.NO_AUDIO;

  var assembler = ThorAppReceiver.createFrameAssembler();
  var status = {
    state: 0, detail: 0, capabilities: 0, size: null, frames: 0, appended: 0, rejected: 0, lastResult: 0,
    kbps: 0, host: null, browser: ThorAppReceiver.describeBrowser(navigator.userAgent)
  };
  status.platform = describePlatform();
  status.platform.apiPatch = ThorAppReceiver.fillMissingWasmPlayerApi(window.tizentvwasm);
  var bytesThisSecond = 0;
  var ring = ThorAppReceiver.createPacketRing(RING_BYTES);
  var ringPointer = 0;
  var reconnectAfterReady = false;
  var announcedAudio = NO_AUDIO;
  var playerAudio = NO_AUDIO;
  var appendAudioToPlayer = ignore;
  var lastKeyRequestAt = 0;
  var rejectStreak = 0;
  var stateSince = performance.now();

  var IDLE_MEDIA = { frame: ignore, audio: ignore };
  var LIVE_MEDIA = { frame: appendFrame, audio: function (message) { appendAudioToPlayer(message); } };
  var media = IDLE_MEDIA;

  var PLAYER_STATES = {};
  PLAYER_STATES[STATE_IDLE] = { media: IDLE_MEDIA, restartAfterMs: 0, startOnConfig: true, enter: ignore };
  PLAYER_STATES[STATE_ATTACHING] = { media: IDLE_MEDIA, restartAfterMs: PLAYER_STUCK_RETRY_MS, startOnConfig: false, enter: ignore };
  PLAYER_STATES[STATE_OPENING] = { media: IDLE_MEDIA, restartAfterMs: PLAYER_STUCK_RETRY_MS, startOnConfig: false, enter: ignore };
  PLAYER_STATES[STATE_READY] = { media: LIVE_MEDIA, restartAfterMs: 0, startOnConfig: false, enter: enterReady };
  PLAYER_STATES[STATE_FAILED] = { media: IDLE_MEDIA, restartAfterMs: PLAYER_FAILED_RETRY_MS, startOnConfig: true, enter: enterFailed };

  var MESSAGE_HANDLERS = {};
  MESSAGE_HANDLERS[ThorProtocol.TYPE_AUDIO_CONFIG] = onAudioConfig;
  MESSAGE_HANDLERS[ThorProtocol.TYPE_AUDIO] = onAudioPacket;
  MESSAGE_HANDLERS[ThorProtocol.TYPE_CONFIG] = onVideoConfig;

  var connection = ThorConnection.create({
    port: PORT,
    path: '/ws?audio=pcm',
    storageKey: STORAGE_KEY,
    connectTimeoutMs: CONNECT_TIMEOUT_MS,
    reconnectDelayMs: RECONNECT_DELAY_MS,
    onNoHost: function () {
      setStatus('Conecte a TV no hotspot do Thor');
    },
    onSearching: function (host) {
      if (status.state !== STATE_READY) {
        setStatus('Procurando o Thor em ' + host + '...');
      }
    },
    onOpen: function (host) {
      rejectStreak = 0;
      status.host = host;
      assembler.awaitKeyFrame();
      announcedAudio = NO_AUDIO;
    },
    onBinary: function (data) {
      handleBinary(new Uint8Array(data));
    },
    onCloseError: function (error) {
      status.closeError = String(error && error.message ? error.message : error);
    },
    onAbandoned: function () {
      bump('reconnects');
    }
  });

  function ignore() {}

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

  function bump(counter) {
    status[counter] = (status[counter] || 0) + 1;
  }

  function setStatus(text) {
    statusView.textContent = text;
    statusView.style.display = text ? 'flex' : 'none';
  }

  function requestKeyFrame() {
    var now = performance.now();
    if (now - lastKeyRequestAt < KEY_REQUEST_COOLDOWN_MS) {
      return;
    }
    lastKeyRequestAt = now;
    assembler.awaitKeyFrame();
    if (connection.sendIfOpen(KEY_FRAME_REQUEST)) {
      bump('keyRequests');
    }
  }

  function noteAppendResult(result) {
    rejectStreak = result === 0 ? 0 : rejectStreak + 1;
    if (rejectStreak >= REJECT_STREAK_FOR_KEY) {
      requestKeyFrame();
    }
  }

  function playerNeedsRestart(now) {
    var limit = PLAYER_STATES[status.state].restartAfterMs;
    return limit > 0 && now - stateSince > limit;
  }

  function watchdog() {
    var now = performance.now();
    if (connection.isSilent(now, STALL_TIMEOUT_MS)) {
      bump('stalls');
      connection.abandon();
    }
    if (playerNeedsRestart(now)) {
      stateSince = now;
      bump('playerRestarts');
      startPlayer(assembler.current());
    }
  }

  function handleBinary(bytes) {
    bytesThisSecond += bytes.length;
    var message = ThorProtocol.parseMessage(bytes);
    var handle = MESSAGE_HANDLERS[message.type] || onVideoFrame;
    handle(message);
  }

  function onAudioConfig(message) {
    announcedAudio = ThorAppReceiver.usableAudio(message);
    bump('audioConfigs');
    status.audioConfigUsable = announcedAudio !== NO_AUDIO;
  }

  function onAudioPacket(message) {
    bump('audioPackets');
    media.audio(message);
  }

  function onVideoConfig(message) {
    var update = assembler.onConfig(message);
    var audioChanged = !ThorAppReceiver.sameAudio(announcedAudio, playerAudio);
    if (update.changed || audioChanged || PLAYER_STATES[status.state].startOnConfig) {
      startPlayer(update.config);
    }
  }

  function onVideoFrame(message) {
    var frame = assembler.onFrame(message);
    if (!frame) {
      return;
    }
    status.frames += 1;
    media.frame(frame);
  }

  function copyToRing(bytes) {
    var pointer = ringPointer + ring.place(bytes.length);
    Module.HEAPU8.set(bytes, pointer);
    return pointer;
  }

  function appendFrame(frame) {
    var pointer = copyToRing(frame.bytes);
    var result = Module._thor_append(pointer, frame.bytes.length, frame.ptsSeconds, frame.isKey ? 1 : 0);
    status.lastResult = result;
    noteAppendResult(result);
    if (frame.isKey) {
      bump('keyFrames');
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
    var packet = assembler.onAudio(message);
    if (!packet) {
      return;
    }
    var pointer = copyToRing(packet.bytes);
    var result = Module._thor_append_audio(pointer, packet.bytes.length, packet.ptsSeconds);
    if (result === 0) {
      bump('audioAppended');
    } else {
      bump('audioRejected');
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
    var hasAudio = audio !== NO_AUDIO;
    assembler.restartTimeline();
    try {
      Module.ccall('thor_start', 'number',
        ['string', 'string', 'number', 'number', 'number', 'number', 'number'],
        [VIDEO_ELEMENT_ID, mime, config.width, config.height, FRAME_RATE, audio.sampleRate, audio.channels]);
      playerAudio = audio;
      appendAudioToPlayer = hasAudio ? appendAudio : ignore;
      status.audio = hasAudio ? audio.sampleRate + ' Hz ' + audio.channels + 'ch' : null;
      video.muted = !hasAudio;
      reconnectAfterReady = true;
    } catch (error) {
      onPlayerState(STATE_FAILED, -1);
    }
  }

  function onPlayerState(state, detail) {
    var changed = state !== status.state;
    if (changed) {
      stateSince = performance.now();
    }
    status.state = state;
    status.detail = detail;
    var rule = PLAYER_STATES[state];
    media = rule.media;
    rule.enter(changed, detail);
  }

  function enterReady(changed, detail) {
    if (reconnectAfterReady && connection.closeCurrent()) {
      reconnectAfterReady = false;
    } else if (changed || detail >= APPEND_ERROR_DETAIL_BASE) {
      requestKeyFrame();
    }
  }

  function enterFailed(changed, detail) {
    setStatus('O player da TV falhou (' + detail + ')');
  }

  function sendReport() {
    connection.sendIfOpen(ThorAppReceiver.buildReport(status));
  }

  function exitApp() {
    try {
      tizen.application.getCurrentApplication().exit();
    } catch (error) {
      window.close();
    }
  }

  document.addEventListener('keydown', function (event) {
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

  window.Module = {
    onPlayerState: onPlayerState,
    onRuntimeInitialized: function () {
      status.capabilities = ThorAppReceiver.attempt(function () { return Module._thor_capabilities(); }, 0);
      if (!ThorAppReceiver.hasWasmPlayer(status.capabilities)) {
        setStatus('Esta TV nao tem o WASM Player');
      }
      ringPointer = Module._malloc(RING_BYTES);
      if (!ringPointer) {
        setStatus('Sem memoria para o video');
        return;
      }
      connection.start();
    }
  };

  setStatus('Iniciando...');
})();
