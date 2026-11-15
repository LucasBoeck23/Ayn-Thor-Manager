const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const Protocol = require('../web/protocol.js');
const Mp4 = require('../web/mp4.js');
const { FRAME_INTERVAL_MICROS, buildMessages, temporaryFile, probe, decodeErrors } = require('./helpers.js');

const FRAME_COUNT = 60;
const WIDTH = 640;
const HEIGHT = 368;

function muxAll(messages) {
  const muxer = Mp4.createMuxer();
  const outputs = [];
  messages.forEach((encoded) => {
    const output = muxer.handle(Protocol.parseMessage(encoded));
    if (output) {
      outputs.push(output);
    }
  });
  return outputs;
}

function writeMp4(outputs, name) {
  const file = temporaryFile(name);
  fs.writeFileSync(file, Buffer.concat(outputs.map((output) => Buffer.from(output.data))));
  return file;
}

test('o primeiro resultado e o segmento de inicializacao com o codec baseline', () => {
  const outputs = muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT));

  assert.strictEqual(outputs[0].kind, 'init');
  assert.match(outputs[0].codec, /^avc1\.42[0-9A-F]{4}$/);
  assert.strictEqual(outputs[0].width, WIDTH);
  assert.strictEqual(outputs[0].height, HEIGHT);
});

test('cada quadro vira exatamente um fragmento', () => {
  const outputs = muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT));

  const fragments = outputs.filter((output) => output.kind === 'fragment');
  assert.strictEqual(fragments.length, FRAME_COUNT);
});

test('o MP4 resultante tem as dimensoes, o codec e a quantidade de quadros corretos segundo o ffprobe', () => {
  const file = writeMp4(muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT)), 'saida.mp4');

  const info = probe(file, ['-count_frames', '-select_streams', 'v:0',
    '-show_entries', 'stream=codec_name,profile,width,height,nb_read_frames',
    '-of', 'default=nw=1']);

  assert.match(info, /codec_name=h264/);
  assert.match(info, /profile=Constrained Baseline/);
  assert.match(info, new RegExp('width=' + WIDTH));
  assert.match(info, new RegExp('height=' + HEIGHT));
  assert.match(info, new RegExp('nb_read_frames=' + FRAME_COUNT));
});

test('o MP4 resultante decodifica sem nenhum erro no ffmpeg', () => {
  const file = writeMp4(muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT)), 'decodifica.mp4');

  assert.strictEqual(decodeErrors(file), '');
});

test('a duracao total acompanha os timestamps recebidos', () => {
  const file = writeMp4(muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT)), 'duracao.mp4');

  const duration = parseFloat(probe(file, ['-show_entries', 'format=duration', '-of', 'default=nw=1:nk=1']));

  const expected = (FRAME_COUNT * FRAME_INTERVAL_MICROS) / 1000000;
  assert.ok(Math.abs(duration - expected) < 0.1, 'duracao ' + duration + ' esperada ' + expected);
});

function fragmentTimes(output) {
  const view = new DataView(output.data.buffer, output.data.byteOffset, output.data.byteLength);
  const text = Buffer.from(output.data).toString('latin1');
  const tfdt = text.indexOf('tfdt');
  const trun = text.indexOf('trun');
  return {
    decodeTicks: view.getUint32(tfdt + 8) * 4294967296 + view.getUint32(tfdt + 12),
    durationTicks: view.getUint32(trun + 16)
  };
}

test('a linha do tempo dos fragmentos e continua sem buracos nem sobreposicao', () => {
  const messages = buildMessages(FRAME_COUNT, WIDTH, HEIGHT);
  const outputs = muxAll(messages).filter((output) => output.kind === 'fragment');

  const times = outputs.map(fragmentTimes);

  for (let index = 1; index < times.length; index++) {
    assert.strictEqual(times[index].decodeTicks, times[index - 1].decodeTicks + times[index - 1].durationTicks);
  }
});

test('um salto grande de timestamp por quadros descartados nao abre buraco na linha do tempo', () => {
  const messages = buildMessages(20, WIDTH, HEIGHT);
  const jumped = messages.map((encoded, index) => {
    const parsed = Protocol.parseMessage(encoded);
    if (index === 0) {
      return encoded;
    }
    const shifted = parsed.ptsMicros + (index > 10 ? 5000000 : 0);
    return Protocol.encodeMessage(parsed.type, shifted, parsed.payload);
  });

  const times = muxAll(jumped).filter((output) => output.kind === 'fragment').map(fragmentTimes);

  for (let index = 1; index < times.length; index++) {
    assert.strictEqual(times[index].decodeTicks, times[index - 1].decodeTicks + times[index - 1].durationTicks);
    assert.ok(times[index].durationTicks <= 9000);
  }
});

test('quadros delta antes do primeiro quadro chave sao descartados', () => {
  const messages = buildMessages(FRAME_COUNT, WIDTH, HEIGHT);
  const config = messages[0];
  const withLeadingDeltas = [config].concat(messages.slice(2, 5), messages.slice(1));

  const outputs = muxAll(withLeadingDeltas);

  assert.strictEqual(outputs[0].kind, 'init');
  const fragments = outputs.filter((output) => output.kind === 'fragment');
  assert.strictEqual(fragments.length, FRAME_COUNT);
});

test('quadros antes da configuracao sao ignorados', () => {
  const messages = buildMessages(FRAME_COUNT, WIDTH, HEIGHT);
  const muxer = Mp4.createMuxer();

  const output = muxer.handle(Protocol.parseMessage(messages[1]));

  assert.strictEqual(output, null);
});

test('configuracao sem SPS e PPS e rejeitada', () => {
  const muxer = Mp4.createMuxer();
  const empty = Protocol.encodeMessage(Protocol.TYPE_CONFIG, 0, new Uint8Array([0, 0, 0, 1, 0x65, 1]), 640, 368);

  assert.throws(() => muxer.handle(Protocol.parseMessage(empty)));
});

test('a string de codec usa perfil, restricoes e nivel do SPS', () => {
  assert.strictEqual(Mp4.codecString(new Uint8Array([0x67, 0x42, 0xc0, 0x1f])), 'avc1.42C01F');
  assert.strictEqual(Mp4.codecString(new Uint8Array([0x67, 0x64, 0x00, 0x28])), 'avc1.640028');
});

function findBox(bytes, type) {
  const index = Buffer.from(bytes).indexOf(type, 0, 'latin1');
  if (index < 4) {
    return null;
  }
  const size = new DataView(bytes.buffer, bytes.byteOffset).getUint32(index - 4);
  return bytes.subarray(index + 4, index - 4 + size);
}

test('perfil High gera MP4 que o ffprobe reconhece como High e decodifica sem erro', () => {
  const outputs = muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT, 'high'));
  const file = writeMp4(outputs, 'high.mp4');

  assert.match(outputs[0].codec, /^avc1\.64[0-9A-F]{4}$/);
  assert.match(probe(file, ['-select_streams', 'v:0', '-show_entries', 'stream=profile', '-of', 'default=nw=1']), /profile=High/);
  assert.strictEqual(decodeErrors(file), '');
});

test('perfil High inclui no avcC os campos de croma e profundidade 4:2:0 8 bits', () => {
  const init = muxAll(buildMessages(5, WIDTH, HEIGHT, 'high'))[0].data;

  const body = findBox(init, 'avcC');

  assert.deepStrictEqual(Array.from(body.subarray(body.length - 4)), [0xfd, 0xf8, 0xf8, 0]);
});

test('perfil Baseline nao recebe os campos extras no avcC', () => {
  const init = muxAll(buildMessages(5, WIDTH, HEIGHT))[0].data;

  const body = findBox(init, 'avcC');
  const ppsLengthOffset = 8 + new DataView(body.buffer, body.byteOffset).getUint16(6) + 1;
  const ppsLength = new DataView(body.buffer, body.byteOffset).getUint16(ppsLengthOffset);

  assert.strictEqual(body.length, ppsLengthOffset + 2 + ppsLength);
});

test('cada fragmento informa se e quadro chave e o instante de decodificacao em segundos', () => {
  const fragments = muxAll(buildMessages(FRAME_COUNT, WIDTH, HEIGHT)).filter((output) => output.kind === 'fragment');

  assert.strictEqual(fragments[0].isKey, true);
  assert.strictEqual(fragments[0].seconds, 0);
  assert.strictEqual(fragments[1].isKey, false);
  fragments.forEach((fragment) => {
    assert.strictEqual(fragment.seconds, fragmentTimes(fragment).decodeTicks / Mp4.TIMESCALE);
  });
});

test('descartar quadros da fila ate o ultimo quadro chave gera MP4 continuo que decodifica sem erro', () => {
  const Live = require('../web/live.js');
  const messages = buildMessages(FRAME_COUNT, WIDTH, HEIGHT).map((encoded) => Protocol.parseMessage(encoded));
  const muxer = Mp4.createMuxer();
  const outputs = [muxer.handle(messages[0])];
  const pending = messages.slice(1, 25).map((message) => ({ message, isKey: message.type === Protocol.TYPE_KEY }));

  const trimmed = Live.dropStaleFrames(pending, 10);
  trimmed.kept.concat(messages.slice(25).map((message) => ({ message }))).forEach((frame) => {
    const output = muxer.handle(frame.message);
    if (output) {
      outputs.push(output);
    }
  });

  assert.ok(trimmed.dropped > 0);
  const times = outputs.filter((output) => output.kind === 'fragment').map(fragmentTimes);
  for (let index = 1; index < times.length; index++) {
    assert.strictEqual(times[index].decodeTicks, times[index - 1].decodeTicks + times[index - 1].durationTicks);
  }
  assert.strictEqual(decodeErrors(writeMp4(outputs, 'descarte.mp4')), '');
});

test('acelerar o muxer encurta a duracao dos quadros sem abrir buraco e o MP4 continua valido', () => {
  const messages = buildMessages(FRAME_COUNT, WIDTH, HEIGHT).map((encoded) => Protocol.parseMessage(encoded));
  const muxer = Mp4.createMuxer();
  const outputs = [];
  messages.forEach((message, index) => {
    if (index === 20) {
      muxer.setSpeed(1.25);
    }
    const output = muxer.handle(message);
    if (output) {
      outputs.push(output);
    }
  });

  const times = outputs.filter((output) => output.kind === 'fragment').map(fragmentTimes);
  const normal = Math.round(FRAME_INTERVAL_MICROS * Mp4.TIMESCALE / 1000000);
  assert.strictEqual(times[10].durationTicks, normal);
  assert.strictEqual(times[40].durationTicks, Math.round(normal / 1.25));
  for (let index = 1; index < times.length; index++) {
    assert.strictEqual(times[index].decodeTicks, times[index - 1].decodeTicks + times[index - 1].durationTicks);
  }
  assert.strictEqual(decodeErrors(writeMp4(outputs, 'acelerado.mp4')), '');
});
