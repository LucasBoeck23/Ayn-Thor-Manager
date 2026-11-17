const test = require('node:test');
const assert = require('node:assert');
const Protocol = require('../../../src/tv/tizen/web/protocol.js');
const Receiver = require('../../../src/tv/tizen/web/receiver.js');

const SPS = [0x67, 0x64, 0x00, 0x1f, 0xac];
const PPS = [0x68, 0xee, 0x3c, 0x80];
const PARAMETER_SETS = new Uint8Array([0, 0, 0, 1].concat(SPS, [0, 0, 0, 1], PPS));
const KEY_PAYLOAD = new Uint8Array([0, 0, 0, 1, 0x65, 0x88, 0x84]);
const DELTA_PAYLOAD = new Uint8Array([0, 0, 0, 1, 0x41, 0x9a]);

function parse(type, ptsMicros, payload, width, height) {
  return Protocol.parseMessage(Protocol.encodeMessage(type, ptsMicros, payload, width, height));
}

test('o codec vem do perfil e do nivel do SPS', () => {
  assert.strictEqual(Receiver.codecFromParameterSets(PARAMETER_SETS), 'avc1.64001F');
  assert.strictEqual(Receiver.codecFromParameterSets(new Uint8Array([0, 0, 0, 1, 0x68, 1])), null);
});

test('o config define tamanho e codec e avisa quando muda', () => {
  const assembler = Receiver.createFrameAssembler();

  const first = assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  const same = assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  const bigger = assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1920, 1080));

  assert.deepStrictEqual([first.changed, same.changed, bigger.changed], [true, false, true]);
  assert.strictEqual(bigger.config.codec, 'avc1.64001F');
});

test('quadros antes do config ou antes do primeiro quadro chave sao ignorados', () => {
  const assembler = Receiver.createFrameAssembler();

  assert.strictEqual(assembler.onFrame(parse(Protocol.TYPE_KEY, 0, KEY_PAYLOAD)), null);
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  assert.strictEqual(assembler.onFrame(parse(Protocol.TYPE_DELTA, 10, DELTA_PAYLOAD)), null);
});

test('o quadro chave leva SPS e PPS na frente e o tempo comeca do zero', () => {
  const assembler = Receiver.createFrameAssembler();
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));

  const key = assembler.onFrame(parse(Protocol.TYPE_KEY, 5000000, KEY_PAYLOAD));
  const delta = assembler.onFrame(parse(Protocol.TYPE_DELTA, 5033333, DELTA_PAYLOAD));

  assert.deepStrictEqual(Array.from(key.bytes), Array.from(PARAMETER_SETS).concat(Array.from(KEY_PAYLOAD)));
  assert.strictEqual(key.isKey, true);
  assert.strictEqual(key.ptsSeconds, 0);
  assert.deepStrictEqual(Array.from(delta.bytes), Array.from(DELTA_PAYLOAD));
  assert.ok(Math.abs(delta.ptsSeconds - 0.033333) < 1e-9);
});

test('depois de reconectar espera um quadro-chave e mantem a linha do tempo do player', () => {
  const assembler = Receiver.createFrameAssembler();
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  assembler.onFrame(parse(Protocol.TYPE_KEY, 1000000, KEY_PAYLOAD));

  assembler.awaitKeyFrame();
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));

  assert.strictEqual(assembler.onFrame(parse(Protocol.TYPE_DELTA, 9000000, DELTA_PAYLOAD)), null);
  assert.strictEqual(assembler.onFrame(parse(Protocol.TYPE_KEY, 9000000, KEY_PAYLOAD)).ptsSeconds, 8);
  assert.strictEqual(assembler.onAudio(parse(Protocol.TYPE_AUDIO, 9020000, new Uint8Array([1]))).ptsSeconds, 8.02);
});

test('um player novo recomeca a linha do tempo no proximo quadro-chave', () => {
  const assembler = Receiver.createFrameAssembler();
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  assembler.onFrame(parse(Protocol.TYPE_KEY, 1000000, KEY_PAYLOAD));

  assembler.restartTimeline();

  assert.strictEqual(assembler.onAudio(parse(Protocol.TYPE_AUDIO, 9000000, new Uint8Array([1]))), null);
  assert.strictEqual(assembler.onFrame(parse(Protocol.TYPE_KEY, 9000000, KEY_PAYLOAD)).ptsSeconds, 0);
});

test('o gateway da rede vem antes do ultimo Thor salvo e valores vazios sao ignorados', () => {
  assert.deepStrictEqual(Receiver.candidateHosts('192.168.151.83', '192.168.52.97'), ['192.168.151.83', '192.168.52.97']);
  assert.deepStrictEqual(Receiver.candidateHosts('192.168.151.83', '192.168.151.83'), ['192.168.151.83']);
  assert.deepStrictEqual(Receiver.candidateHosts('0.0.0.0', null), []);
  assert.deepStrictEqual(Receiver.candidateHosts(undefined, ''), []);
});

test('o resumo diz se a TV tem a latencia ultra baixa', () => {
  const report = Receiver.buildReport({
    state: 3, detail: 0, capabilities: Receiver.CAPABILITY_EMSS | Receiver.CAPABILITY_ULTRA_LOW_LATENCY,
    size: '1280x720', frames: 90, appended: 88, rejected: 2, kbps: 5999.6
  });

  assert.strictEqual(report.split('\n')[0],
    'app tizen | tocando | WASM Player sim | latencia ultra baixa sim | escolha de decoder nao | 1280x720 | quadros 90 | aceitos 88 | recusados 2 | sem audio | controles 0 | 6000 kbps');
});

test('quando a TV tem o player mas nao o lista, a lista e completada com a versao certa', () => {
  function Track() {}
  Object.defineProperty(Track.prototype, 'sessionId', { get() { return 0; } });
  const wasm = { ElementaryMediaStreamSource: function () {}, ElementaryMediaTrack: Track, availableApis: [] };

  assert.strictEqual(Receiver.fillMissingWasmPlayerApi(wasm), 'completada 0.9');
  assert.deepStrictEqual(wasm.availableApis, [
    { name: 'ElementaryMediaStreamSource', version: '0.9', apiLevels: [1], features: ['base-emss'] }
  ]);
});

test('sem sessionId na trilha a versao legada e usada', () => {
  const wasm = { ElementaryMediaStreamSource: function () {}, ElementaryMediaTrack: function () {}, availableApis: [] };

  assert.strictEqual(Receiver.fillMissingWasmPlayerApi(wasm), 'completada 0.1');
  assert.deepStrictEqual(wasm.availableApis[0].features, ['legacy-emss']);
});

test('se a TV ja lista o player ou nao tem player, nada muda', () => {
  const listed = [{ name: 'ElementaryMediaStreamSource', apiLevels: [1, 2] }];
  const wasm = { ElementaryMediaStreamSource: function () {}, availableApis: listed };

  assert.strictEqual(Receiver.fillMissingWasmPlayerApi(wasm), 'lista da TV');
  assert.strictEqual(wasm.availableApis, listed);
  assert.strictEqual(Receiver.fillMissingWasmPlayerApi(undefined), 'sem player');
  assert.strictEqual(Receiver.fillMissingWasmPlayerApi({}), 'sem player');
});

function audioConfigMessage(sampleRate, channels, format) {
  const out = new Uint8Array(9 + 6);
  out[0] = Protocol.TYPE_AUDIO_CONFIG;
  new DataView(out.buffer).setUint32(9, sampleRate);
  out[13] = channels;
  out[14] = format;
  return Protocol.parseMessage(out);
}

test('a config de audio PCM do Thor e reconhecida', () => {
  const audio = Receiver.usableAudio(audioConfigMessage(48000, 2, Protocol.AUDIO_FORMAT_PCM_S16LE));

  assert.deepStrictEqual(audio, { sampleRate: 48000, channels: 2 });
  assert.strictEqual(Receiver.usableAudio(audioConfigMessage(48000, 6, 1)), null);
  assert.strictEqual(Receiver.usableAudio(audioConfigMessage(48000, 2, 9)), null);
  assert.ok(Receiver.sameAudio(audio, { sampleRate: 48000, channels: 2 }));
  assert.ok(!Receiver.sameAudio(audio, null));
  assert.ok(Receiver.sameAudio(null, null));
});

test('o audio usa a mesma linha do tempo do video e espera o primeiro quadro-chave', () => {
  const assembler = Receiver.createFrameAssembler();
  assembler.onConfig(parse(Protocol.TYPE_CONFIG, 0, PARAMETER_SETS, 1280, 720));
  const pcm = new Uint8Array([1, 2, 3, 4]);

  assert.strictEqual(assembler.onAudio(parse(Protocol.TYPE_AUDIO, 900000, pcm)), null);
  assembler.onFrame(parse(Protocol.TYPE_KEY, 1000000, KEY_PAYLOAD));

  assert.strictEqual(assembler.onAudio(parse(Protocol.TYPE_AUDIO, 990000, pcm)), null);
  const packet = assembler.onAudio(parse(Protocol.TYPE_AUDIO, 1020000, pcm));
  assert.strictEqual(packet.ptsSeconds, 0.02);
  assert.deepStrictEqual(Array.from(packet.bytes), [1, 2, 3, 4]);
});

test('os controles ligados na TV entram no relatorio com botoes apertados e eixos', () => {
  const pad = {
    index: 1,
    id: 'Mayflash Wiimote PC Adapter (Vendor: 0079 Product: 1802)',
    mapping: '',
    buttons: [{ pressed: false }, { pressed: true }, { pressed: false }, { pressed: true }],
    axes: [0.123, -1, 0.5049]
  };

  assert.deepStrictEqual(Receiver.describeGamepads([null, pad]), [{
    index: 1,
    id: 'Mayflash Wiimote PC Adapter (Vendor: 0079 Product: 1802)',
    mapping: '',
    buttons: 4,
    axes: [0.12, -1, 0.5],
    pressed: [1, 3]
  }]);
  assert.deepStrictEqual(Receiver.describeGamepads(null), []);
});

test('o anel de pacotes reaproveita a memoria em ordem e so volta ao inicio quando nao cabe', () => {
  const ring = Receiver.createPacketRing(100);

  assert.deepStrictEqual([ring.place(40), ring.place(40), ring.place(30), ring.place(10)], [0, 40, 0, 30]);
  assert.strictEqual(ring.place(101), -1);
  assert.strictEqual(ring.place(0), -1);
});

test('identifica o navegador da Samsung TV pelo user agent', () => {
  const tizen = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36';
  const browser = 'Mozilla/5.0 (SMART-TV; Linux; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/5.0 Chrome/94.0.4606.31 TV Safari/537.36';

  assert.strictEqual(Receiver.describeBrowser(tizen), 'Tizen 6.0');
  assert.strictEqual(Receiver.describeBrowser(browser), 'Tizen 7.0 SamsungBrowser 5.0 Chrome 94');
  assert.strictEqual(Receiver.describeBrowser('curl/8'), 'navegador desconhecido');
});

test('o comando do Thor liga e desliga os dados na tela', () => {
  assert.deepStrictEqual(Receiver.parseControl('{"showStats":true}'), { showStats: true });
  assert.deepStrictEqual(Receiver.parseControl('{"showStats":false}'), { showStats: false });
});

test('comandos invalidos sao ignorados', () => {
  assert.strictEqual(Receiver.parseControl('nao e json'), null);
  assert.strictEqual(Receiver.parseControl('null'), null);
  assert.deepStrictEqual(Receiver.parseControl('{"showStats":"sim"}'), {});
});
