// The two things cheerio's parsers take from Node's util: inherits and (rarely) format.
function inherits(ctor, superCtor) {
  ctor.super_ = superCtor;
  Object.setPrototypeOf(ctor.prototype, superCtor.prototype);
}
function format() { return Array.prototype.map.call(arguments, String).join(" "); }
module.exports = { inherits: inherits, format: format };
