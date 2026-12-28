/** Browser-side image captcha: random text drawn on a canvas (no server call). */
const CHARS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export interface Captcha {
  text: string;
  image: string;
}

function rand(n: number): number {
  const a = new Uint32Array(1);
  crypto.getRandomValues(a);
  return a[0] % n;
}

export function makeCaptcha(length = 5): Captcha {
  let text = '';
  for (let i = 0; i < length; i++) text += CHARS[rand(CHARS.length)];

  const w = 170, h = 54;
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const g = canvas.getContext('2d');
  if (!g) return { text, image: '' };

  const bg = g.createLinearGradient(0, 0, w, h);
  bg.addColorStop(0, 'rgb(232,245,233)');
  bg.addColorStop(1, 'rgb(255,248,225)');
  g.fillStyle = bg;
  g.fillRect(0, 0, w, h);
  for (let i = 0; i < 120; i++) {
    g.fillStyle = `rgb(${120 + rand(100)},${140 + rand(100)},${120 + rand(100)})`;
    g.fillRect(rand(w), rand(h), 2, 2);
  }
  for (let i = 0; i < 5; i++) {
    g.strokeStyle = `rgba(${rand(140)},${80 + rand(100)},${rand(120)},0.55)`;
    g.lineWidth = 1 + Math.random();
    g.beginPath();
    g.moveTo(rand(w), rand(h));
    g.lineTo(rand(w), rand(h));
    g.stroke();
  }
  g.font = 'bold 30px sans-serif';
  g.textBaseline = 'alphabetic';
  let x = 14;
  for (const c of text) {
    g.save();
    g.translate(x, 36 + rand(8) - 4);
    g.rotate((Math.random() - 0.5) * 0.6);
    g.transform(1, 0, (Math.random() - 0.5) * 0.4, 1, 0, 0);
    g.fillStyle = `rgb(${10 + rand(60)},${60 + rand(70)},${20 + rand(50)})`;
    g.fillText(c, 0, 0);
    g.restore();
    x += 28 + rand(4);
  }
  g.strokeStyle = 'rgba(27,94,32,0.63)';
  g.lineWidth = 1.6;
  const y0 = 20 + rand(14);
  g.beginPath();
  for (let i = 0; i <= w; i += 4) {
    const y = y0 + Math.sin(i / 14) * 6;
    if (i === 0) g.moveTo(i, y);
    else g.lineTo(i, y);
  }
  g.stroke();
  return { text, image: canvas.toDataURL('image/png') };
}

export function captchaMatches(expected: string, typed: string): boolean {
  return !!expected && typed.replace(/\s+/g, '').toUpperCase() === expected;
}
