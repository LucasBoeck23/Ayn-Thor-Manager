(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.ThorRtc = factory();
  }
})(typeof self !== 'undefined' ? self : this, function () {
  var GATHER_TIMEOUT_MS = 1500;
  var PLAY_TIMEOUT_MS = 10000;
  var RECONNECT_DELAY_MS = 1000;
  var STATS_INTERVAL_MS = 1000;
  var HELPER_CODECS = ['video/rtx', 'video/red', 'video/ulpfec', 'video/flexfec-03'];

  function isSupported(win) {
    return Boolean(win) && typeof win.RTCPeerConnection === 'function';
  }

  function mimeOf(codec) {
    return String(codec.mimeType || '').toLowerCase();
  }

  function preferH264(codecs) {
    var h264 = [];
    var media = [];
    var helpers = [];
    codecs.forEach(function (codec) {
      var mime = mimeOf(codec);
      if (mime === 'video/h264') {
        h264.push(codec);
      } else if (HELPER_CODECS.indexOf(mime) !== -1) {
        helpers.push(codec);
      } else {
        media.push(codec);
      }
    });
    return h264.concat(media, helpers);
  }

  function parseSignal(text) {
    var parsed;
    try {
      parsed = JSON.parse(text);
    } catch (error) {
      return null;
    }
    if (!parsed || typeof parsed !== 'object' || typeof parsed.type !== 'string') {
      return null;
    }
    return parsed;
  }

  function numberOr(value, fallback) {
    return typeof value === 'number' && isFinite(value) ? value : fallback;
  }

  function perItem(totalNow, totalBefore, countNow, countBefore) {
    var count = countNow - countBefore;
    if (count <= 0) {
      return null;
    }
    return (totalNow - totalBefore) * 1000 / count;
  }

  function summarizeInbound(reports, previous) {
    var inbound = null;
    reports.forEach(function (report) {
      if (report.type === 'inbound-rtp' && (report.kind === 'video' || report.mediaType === 'video')) {
        inbound = report;
      }
    });
    if (!inbound) {
      return { stats: null, snapshot: previous };
    }
    var snapshot = {
      timestamp: numberOr(inbound.timestamp, 0),
      bytesReceived: numberOr(inbound.bytesReceived, 0),
      framesDecoded: numberOr(inbound.framesDecoded, 0),
      totalDecodeTime: numberOr(inbound.totalDecodeTime, 0),
      jitterBufferDelay: numberOr(inbound.jitterBufferDelay, 0),
      jitterBufferEmittedCount: numberOr(inbound.jitterBufferEmittedCount, 0)
    };
    var before = previous || {
      timestamp: snapshot.timestamp, bytesReceived: snapshot.bytesReceived, framesDecoded: 0,
      totalDecodeTime: 0, jitterBufferDelay: 0, jitterBufferEmittedCount: 0
    };
    var elapsedSeconds = (snapshot.timestamp - before.timestamp) / 1000;
    var stats = {
      width: numberOr(inbound.frameWidth, null),
      height: numberOr(inbound.frameHeight, null),
      fps: numberOr(inbound.framesPerSecond, null),
      kbps: elapsedSeconds > 0 ? Math.round((snapshot.bytesReceived - before.bytesReceived) * 8 / elapsedSeconds / 1000) : null,
      jitterMs: perItem(snapshot.jitterBufferDelay, before.jitterBufferDelay, snapshot.jitterBufferEmittedCount, before.jitterBufferEmittedCount),
      decodeMs: perItem(snapshot.totalDecodeTime, before.totalDecodeTime, snapshot.framesDecoded, before.framesDecoded),
      packetsLost: numberOr(inbound.packetsLost, 0),
      framesDropped: numberOr(inbound.framesDropped, 0),
      freezes: numberOr(inbound.freezeCount, 0),
      nacks: numberOr(inbound.nackCount, 0),
      decoder: typeof inbound.decoderImplementation === 'string' ? inbound.decoderImplementation : null
    };
    return { stats: stats, snapshot: snapshot };
  }

  function rounded(value, suffix) {
    return value === null || value === undefined ? '?' : Math.round(value) + suffix;
  }

  function describe(stats) {
    if (!stats) {
      return 'webrtc sem dados';
    }
    var size = stats.width && stats.height ? stats.width + 'x' + stats.height : '?';
    return [
      'webrtc ' + size + ' ' + rounded(stats.fps, ' fps'),
      'jitter ' + rounded(stats.jitterMs, ' ms'),
      'decode ' + rounded(stats.decodeMs, ' ms'),
      rounded(stats.kbps, ' kbps'),
      'pacotes perdidos ' + stats.packetsLost,
      'quadros descartados ' + stats.framesDropped,
      'congelou ' + stats.freezes,
      'decoder ' + (stats.decoder || '?')
    ].join(' | ');
  }

  function trySet(target, key, value) {
    try {
      target[key] = value;
      return true;
    } catch (error) {
      return false;
    }
  }

  function lowerLatency(receiver) {
    if (!receiver) {
      return;
    }
    trySet(receiver, 'playoutDelayHint', 0);
    trySet(receiver, 'jitterBufferTarget', 0);
  }

  function waitForGathering(connection) {
    return new Promise(function (resolve) {
      if (connection.iceGatheringState === 'complete') {
        resolve();
        return;
      }
      var timer = setTimeout(resolve, GATHER_TIMEOUT_MS);
      connection.addEventListener('icegatheringstatechange', function () {
        if (connection.iceGatheringState === 'complete') {
          clearTimeout(timer);
          resolve();
        }
      });
    });
  }

  function preferReceiveCodecs(connection, win) {
    var receiverClass = win.RTCRtpReceiver;
    if (!receiverClass || typeof receiverClass.getCapabilities !== 'function') {
      return;
    }
    var capabilities = receiverClass.getCapabilities('video');
    if (!capabilities || !capabilities.codecs) {
      return;
    }
    var ordered = preferH264(capabilities.codecs);
    connection.getTransceivers().forEach(function (transceiver) {
      if (typeof transceiver.setCodecPreferences === 'function') {
        try {
          transceiver.setCodecPreferences(ordered);
        } catch (error) {}
      }
    });
  }

  function run(options) {
    var win = options.window || window;
    var video = options.video;
    var socket = null;
    var connection = null;
    var disposed = false;
    var fellBack = false;
    var playingConfirmed = false;
    var playTimer = null;
    var reconnectTimer = null;
    var previousSnapshot = null;
    var remoteReady = false;
    var pendingCandidates = [];
    var statsTimer = setInterval(collectStats, STATS_INTERVAL_MS);

    function onPlaying() {
      playingConfirmed = true;
      clearTimeout(playTimer);
      options.setWaiting(false);
    }

    video.addEventListener('playing', onPlaying);

    function send(message) {
      if (socket && socket.readyState === win.WebSocket.OPEN) {
        socket.send(JSON.stringify(message));
      }
    }

    function closePeer() {
      clearTimeout(playTimer);
      if (connection) {
        try {
          connection.close();
        } catch (error) {}
      }
      connection = null;
      previousSnapshot = null;
      remoteReady = false;
      pendingCandidates = [];
    }

    function addCandidate(peer, signal) {
      var init = { candidate: signal.candidate, sdpMid: signal.sdpMid, sdpMLineIndex: signal.sdpMLineIndex };
      peer.addIceCandidate(init).catch(function () {});
    }

    function fallback(reason) {
      if (fellBack || disposed) {
        return;
      }
      fellBack = true;
      dispose();
      options.onFallback(reason);
    }

    function acceptOffer(sdp) {
      closePeer();
      playingConfirmed = false;
      var peer = new win.RTCPeerConnection({ iceServers: [], bundlePolicy: 'max-bundle' });
      connection = peer;
      peer.ontrack = function (event) {
        lowerLatency(event.receiver);
        if (event.track && event.track.kind === 'audio' && typeof options.onAudio === 'function') {
          options.onAudio();
        }
        var stream = event.streams && event.streams[0] ? event.streams[0] : new win.MediaStream([event.track]);
        if (video.srcObject !== stream) {
          video.srcObject = stream;
        }
        var playing = video.play();
        if (playing && typeof playing.catch === 'function') {
          playing.catch(function () {});
        }
      };
      peer.onconnectionstatechange = function () {
        if (connection === peer && peer.connectionState === 'failed') {
          fallback('a conexao WebRTC falhou');
        }
      };
      playTimer = setTimeout(function () {
        if (connection === peer && !playingConfirmed) {
          fallback('o video WebRTC nao comecou');
        }
      }, PLAY_TIMEOUT_MS);
      peer.setRemoteDescription({ type: 'offer', sdp: sdp })
        .then(function () {
          remoteReady = true;
          pendingCandidates.splice(0).forEach(function (signal) {
            addCandidate(peer, signal);
          });
          preferReceiveCodecs(peer, win);
          return peer.createAnswer();
        })
        .then(function (answer) {
          return peer.setLocalDescription(answer);
        })
        .then(function () {
          return waitForGathering(peer);
        })
        .then(function () {
          if (connection === peer) {
            send({ type: 'answer', sdp: peer.localDescription.sdp });
          }
        })
        .catch(function (error) {
          fallback('negociacao falhou: ' + (error && error.message ? error.message : error));
        });
    }

    function handleSignal(signal) {
      if (signal.type === 'offer' && typeof signal.sdp === 'string') {
        acceptOffer(signal.sdp);
      } else if (signal.type === 'candidate' && typeof signal.candidate === 'string') {
        if (connection && remoteReady) {
          addCandidate(connection, signal);
        } else if (connection) {
          pendingCandidates.push(signal);
        }
      } else if (signal.type === 'bye') {
        closePeer();
        options.setWaiting(true);
      } else if (signal.type === 'unavailable') {
        fallback(signal.reason || 'WebRTC indisponivel no Thor');
      }
    }

    function connect() {
      if (disposed) {
        return;
      }
      var opened;
      try {
        opened = new win.WebSocket(options.endpoint);
      } catch (error) {
        reconnectTimer = setTimeout(connect, RECONNECT_DELAY_MS);
        return;
      }
      socket = opened;
      opened.onmessage = function (event) {
        if (typeof event.data !== 'string') {
          return;
        }
        var signal = parseSignal(event.data);
        if (signal) {
          handleSignal(signal);
        } else {
          options.onControlText(event.data);
        }
      };
      opened.onclose = function () {
        if (socket !== opened) {
          return;
        }
        closePeer();
        if (!disposed) {
          options.setWaiting(true);
          reconnectTimer = setTimeout(connect, RECONNECT_DELAY_MS);
        }
      };
      opened.onerror = function () {
        opened.close();
      };
    }

    function collectStats() {
      var peer = connection;
      if (!peer || typeof peer.getStats !== 'function') {
        return;
      }
      peer.getStats().then(function (report) {
        if (connection !== peer) {
          return;
        }
        var list = [];
        report.forEach(function (entry) {
          list.push(entry);
        });
        var summary = summarizeInbound(list, previousSnapshot);
        previousSnapshot = summary.snapshot;
        if (summary.stats) {
          options.onStats(summary.stats);
        }
      }).catch(function () {
        previousSnapshot = null;
      });
    }

    function dispose() {
      disposed = true;
      clearInterval(statsTimer);
      clearTimeout(reconnectTimer);
      closePeer();
      video.removeEventListener('playing', onPlaying);
      if (socket) {
        socket.onmessage = null;
        socket.onclose = null;
        socket.onerror = null;
        try {
          socket.close();
        } catch (error) {}
      }
      socket = null;
      video.srcObject = null;
    }

    connect();

    return {
      currentSocket: function () {
        return socket;
      },
      dispose: dispose
    };
  }

  return {
    isSupported: isSupported,
    preferH264: preferH264,
    parseSignal: parseSignal,
    summarizeInbound: summarizeInbound,
    describe: describe,
    run: run
  };
});
