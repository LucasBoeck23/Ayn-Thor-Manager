const test = require('node:test');
const assert = require('node:assert');
const Protocol = require('../web/protocol.js');

test('encode e parse preservam tipo, pts e payload de um quadro', () => {
  const payload = new Uint8Array([0, 0, 0, 1, 0x65, 1, 2, 3]);
  const pts = 5000000123;

  const parsed = Protocol.parseMessage(Protocol.encodeMessage(Protocol.TYPE_KEY, pts, payload));

  assert.strictEqual(parsed.type, Protocol.TYPE_KEY);
  assert.strictEqual(parsed.ptsMicros, pts);
  assert.deepStrictEqual(Array.from(parsed.payload), Array.from(payload));
});

test('encode e parse preservam largura e altura na configuracao', () => {
  const payload = new Uint8Array([0, 0, 0, 1, 0x67, 0x42, 0xc0, 0x1f]);

  const parsed = Protocol.parseMessage(Protocol.encodeMessage(Protocol.TYPE_CONFIG, 0, payload, 1280, 720));

  assert.strictEqual(parsed.type, Protocol.TYPE_CONFIG);
  assert.strictEqual(parsed.width, 1280);
  assert.strictEqual(parsed.height, 720);
  assert.deepStrictEqual(Array.from(parsed.payload), Array.from(payload));
});

test('parse rejeita mensagem menor que o cabecalho', () => {
  assert.throws(() => Protocol.parseMessage(new Uint8Array([1, 2, 3])));
});

test('splitAnnexB separa NALs com start codes de 3 e 4 bytes', () => {
  const stream = new Uint8Array([
    0, 0, 0, 1, 0x67, 0xaa,
    0, 0, 1, 0x68, 0xbb, 0xcc,
    0, 0, 0, 1, 0x65, 0xdd
  ]);

  const nals = Protocol.splitAnnexB(stream);

  assert.strictEqual(nals.length, 3);
  assert.deepStrictEqual(Array.from(nals[0]), [0x67, 0xaa]);
  assert.deepStrictEqual(Array.from(nals[1]), [0x68, 0xbb, 0xcc]);
  assert.deepStrictEqual(Array.from(nals[2]), [0x65, 0xdd]);
});

test('toLengthPrefixed descarta SPS, PPS e AUD e prefixa o tamanho de 4 bytes', () => {
  const nals = [
    new Uint8Array([0x09, 0xf0]),
    new Uint8Array([0x67, 1]),
    new Uint8Array([0x68, 2]),
    new Uint8Array([0x65, 9, 8, 7])
  ];

  const sample = Protocol.toLengthPrefixed(nals);

  assert.deepStrictEqual(Array.from(sample), [0, 0, 0, 4, 0x65, 9, 8, 7]);
});

test('findNal localiza o tipo pedido e devolve null quando nao existe', () => {
  const nals = [new Uint8Array([0x67, 1]), new Uint8Array([0x68, 2])];

  assert.deepStrictEqual(Array.from(Protocol.findNal(nals, Protocol.NAL_PPS)), [0x68, 2]);
  assert.strictEqual(Protocol.findNal(nals, 5), null);
});
