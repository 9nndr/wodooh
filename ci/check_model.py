#!/usr/bin/env python3
"""Verify the model bundled in the APK: correct input/output contract and a real 4x pass."""
import sys
import numpy as np
import onnxruntime as ort

path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/model.onnx"
sess = ort.InferenceSession(path, providers=["CPUExecutionProvider"])
inp = sess.get_inputs()[0]
out = sess.get_outputs()[0]
print("input ", inp.name, inp.shape, inp.type)
print("output", out.name, out.shape, out.type)
assert inp.name == "input", f"unexpected input name {inp.name}"

w, h = 48, 32
x = (np.random.default_rng(0).random((1, 3, h, w)).astype(np.float32))
y = sess.run(None, {"input": x})[0]
print("out shape", y.shape, "range", float(y.min()), float(y.max()))
assert y.shape == (1, 3, h * 4, w * 4), f"not a 4x upscale: {y.shape}"
assert np.isfinite(y).all(), "non-finite output"
assert float(y.max() - y.min()) > 0.05, "flat output"
print("model OK")
