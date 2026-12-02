// Bath accessories (bath.js, Dec 1): the kind to the library name, placed with its height.
const assert = require("assert");
const BA = require("../sitedraft/bath.js");

assert.strictEqual(BA.accessoryName("towel bar"), "Towel Bar 24\"");
assert.strictEqual(BA.accessoryName("Towel bar", 36), "Towel Bar 36\"");
assert.strictEqual(BA.accessoryName("robe hook"), "Robe Hook");
assert.strictEqual(BA.accessoryName("toilet paper holder"), "Toilet Paper Holder");
assert.throws(() => BA.accessoryName("towel bar", 20), /18/);
assert.throws(() => BA.accessoryName("soap dish"), /kind/);

const state = { scale: { ratio: 48 }, elements: [] };
const out = BA.placeBathAccessory(state, { kind: "robe hook", x: 10, y: 20, height: "66" });
const sym = out.state.elements[0];
assert.strictEqual(sym.symbolName, "Robe Hook");
assert.strictEqual(sym.properties.accHeightIn, 66);
assert.strictEqual(out.result.heightToMiddle, "66\"");
const tp = BA.placeBathAccessory(state, { kind: "paper holder", x: 0, y: 0 });
assert.strictEqual(tp.result.heightToMiddle, "26\"");
console.log("bath accessories: ok");
