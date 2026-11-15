const test = require('node:test');
const assert = require('node:assert');
const Rtc = require('../web/rtc.js');
const Live = require('../web/live.js');

test('WebRTC so e usado quando o navegador tem RTCPeerConnection', () => {
  assert.strictEqual(Rtc.isSupported({ RTCPeerConnection: function () {} }), true);
  assert.strictEqual(Rtc.isSupported({}), false);
  assert.strictEqual(Rtc.isSupported(null), false);
});

test('H.264 vai primeiro e os codecs auxiliares por ultimo', () => {
  const codecs = [
    { mimeType: 'video/VP8' }, { mimeType: 'video/rtx' }, { mimeType: 'video/H264', sdpFmtpLine: 'a' },
    { mimeType: 'video/red' }, { mimeType: 'video/VP9' }, { mimeType: 'video/H264', sdpFmtpLine: 'b' },
    { mimeType: 'video/ulpfec' }
  ];

  const ordered = Rtc.preferH264(codecs).map((codec) => codec.mimeType + (codec.sdpFmtpLine || ''));

  assert.deepStrictEqual(ordered, [
    'video/H264a', 'video/H264b', 'video/VP8', 'video/VP9', 'video/rtx', 'video/red', 'video/ulpfec'
  ]);
});

test('mensagens de negociacao tem tipo, o resto e controle', () => {
  assert.deepStrictEqual(Rtc.parseSignal('{"type":"offer","sdp":"v=0"}'), { type: 'offer', sdp: 'v=0' });
  assert.strictEqual(Rtc.parseSignal('{"showStats":true}'), null);
  assert.strictEqual(Rtc.parseSignal('nao e json'), null);
});

function inbound(overrides) {
  return Object.assign({
    type: 'inbound-rtp', kind: 'video', timestamp: 1000, bytesReceived: 0, framesDecoded: 0, totalDecodeTime: 0,
    jitterBufferDelay: 0, jitterBufferEmittedCount: 0, frameWidth: 1280, frameHeight: 720, framesPerSecond: 30,
    packetsLost: 0, framesDropped: 0, freezeCount: 0, nackCount: 0, decoderImplementation: 'ExternalDecoder'
  }, overrides);
}

test('o resumo do WebRTC mede jitter, decodificacao e kbps no ultimo intervalo', () => {
  const first = Rtc.summarizeInbound([inbound({})], null);
  const second = Rtc.summarizeInbound([
    { type: 'candidate-pair' },
    inbound({
      timestamp: 2000, bytesReceived: 750000, framesDecoded: 30, totalDecodeTime: 0.15,
      jitterBufferDelay: 0.9, jitterBufferEmittedCount: 30, packetsLost: 2, framesDropped: 1
    })
  ], first.snapshot);

  assert.strictEqual(second.stats.kbps, 6000);
  assert.ok(Math.abs(second.stats.jitterMs - 30) < 1e-9);
  assert.ok(Math.abs(second.stats.decodeMs - 5) < 1e-9);
  assert.strictEqual(second.stats.decoder, 'ExternalDecoder');
  assert.strictEqual(Rtc.describe(second.stats),
    'webrtc 1280x720 30 fps | jitter 30 ms | decode 5 ms | 6000 kbps | pacotes perdidos 2 | quadros descartados 1 | congelou 0 | decoder ExternalDecoder');
});

test('sem fluxo de video nao ha resumo', () => {
  const result = Rtc.summarizeInbound([{ type: 'inbound-rtp', kind: 'audio' }], null);

  assert.strictEqual(result.stats, null);
  assert.strictEqual(Rtc.describe(null), 'webrtc sem dados');
});

test('o relatorio no modo WebRTC leva o resumo do WebRTC', () => {
  const report = Live.buildReport(
    { mode: 'webrtc', rtcSummary: 'webrtc 1280x720 30 fps | jitter 30 ms' },
    { userAgent: 'Tizen 6.5' }
  );

  assert.strictEqual(report.split('\n')[0], 'webrtc 1280x720 30 fps | jitter 30 ms | Tizen 6.5');
});
