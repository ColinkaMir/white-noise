// Noise generator for the web version: the same recipes as the Android app (NoiseEngine.kt).
// Every sample is computed live, so there is no loop and no seam.

const BLEND_S = 1.5;
const MASTER = 1.3;
const lowpass = hz => 1 - Math.exp(-2 * Math.PI * hz / sampleRate);

class Channel {
  constructor(seed) {
    this.seed = seed | 0;
    this.b = new Float32Array(7);
    this.brown = 0; this.soft = 0; this.deep = 0; this.r1 = 0; this.r2 = 0;
    this.aSoft = lowpass(2000); this.aDeep = lowpass(400); this.aRumble = lowpass(200);
  }
  // `on` says which sounds are audible; only the filters they need are computed.
  next(mix, on) {
    let s = this.seed;
    s ^= s << 13; s ^= s >>> 17; s ^= s << 5;
    this.seed = s;
    const w = (s >> 8) / 8388608;
    let out = mix[0] * w * 0.26;
    if (on[1]) { this.soft += this.aSoft * (w - this.soft); out += mix[1] * this.soft * 0.72; }
    let pink = 0;
    if (on[2] || on[3]) {
      const b = this.b;
      b[0] = 0.99886 * b[0] + w * 0.0555179; b[1] = 0.99332 * b[1] + w * 0.0750759;
      b[2] = 0.96900 * b[2] + w * 0.1538520; b[3] = 0.86650 * b[3] + w * 0.3104856;
      b[4] = 0.55000 * b[4] + w * 0.5329522; b[5] = -0.7616 * b[5] - w * 0.0168980;
      pink = (b[0] + b[1] + b[2] + b[3] + b[4] + b[5] + b[6] + w * 0.5362) * 0.085;
      b[6] = w * 0.115926;
      out += mix[2] * pink;
    }
    if (on[3] || on[4] || on[5] || on[6]) {
      this.brown = (this.brown + 0.02 * w) / 1.02;
      const br = this.brown * 2.6;
      out += mix[3] * (pink + br) * 0.6 + mix[4] * br;
      if (on[5]) { this.deep += this.aDeep * (this.brown - this.deep); out += mix[5] * this.deep * 3.05; }
      if (on[6]) {
        this.r1 += this.aRumble * (this.brown - this.r1); this.r2 += this.aRumble * (this.r1 - this.r2);
        out += mix[6] * this.r2 * 3.88;
      }
    }
    return out;
  }
}

class NoiseProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    this.left = new Channel(0x9E3779B9);
    this.right = new Channel(0x7F4A7C15);
    this.mix = new Float32Array(7);
    this.on = new Uint8Array(7);
    this.sound = 4; this.fadeIn = 8; this.fadeOut = 3;
    this.env = 0; this.playing = false; this.stopped = true;
    this.port.onmessage = ({ data }) => {
      if ('sound' in data) this.sound = data.sound;
      if ('fadeIn' in data) this.fadeIn = data.fadeIn;
      if ('fadeOut' in data) this.fadeOut = data.fadeOut;
      if (data.cmd === 'play') { this.playing = true; this.stopped = false; }
      if (data.cmd === 'stop') this.playing = false;
    };
    this.mix[this.sound] = 1;
  }
  process(inputs, outputs) {
    const [l, r] = outputs[0];
    const target = this.playing ? 1 : 0;
    const up = 1 / (this.fadeIn * sampleRate), down = 1 / (this.fadeOut * sampleRate);
    const blend = 1 / (BLEND_S * sampleRate);
    const mix = this.mix, s = this.sound, on = this.on;
    // A sound is audible while it is selected or still fading out after a switch.
    for (let k = 0; k < 7; k++) on[k] = k === s || mix[k] > 0 ? 1 : 0;
    let env = this.env;
    for (let i = 0; i < l.length; i++) {
      env = env < target ? Math.min(target, env + up) : Math.max(target, env - down);
      for (let k = 0; k < 7; k++) {
        if (!on[k]) continue;
        const t = k === s ? 1 : 0;
        mix[k] = mix[k] < t ? Math.min(t, mix[k] + blend) : Math.max(t, mix[k] - blend);
      }
      const g = env * env * MASTER; // squared ramp sounds even to the ear
      l[i] = g * this.left.next(mix, on);
      if (r) r[i] = g * this.right.next(mix, on);
    }
    this.env = env;
    if (env === 0 && !this.playing && !this.stopped) {
      this.stopped = true;
      this.port.postMessage({ state: 'stopped' });
    }
    return true;
  }
}

registerProcessor('noise', NoiseProcessor);
