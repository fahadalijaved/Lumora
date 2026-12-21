// cheerio.load() never streams; the stream parsers only need these classes to exist.
function Stream() {}
function Writable() {}
function Readable() {}
function Transform() {}
function Duplex() {}
[Writable, Readable, Transform, Duplex].forEach(function (c) { Object.setPrototypeOf(c.prototype, Stream.prototype); });
Stream.Writable = Writable; Stream.Readable = Readable; Stream.Transform = Transform; Stream.Duplex = Duplex; Stream.Stream = Stream;
module.exports = Stream;
