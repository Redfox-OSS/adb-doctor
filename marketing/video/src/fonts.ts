import {continueRender, delayRender, staticFile} from 'remotion';

// macOS's own SF Pro and SF Pro Rounded, copied locally by scripts/prepare-fonts.sh (not committed).
let started = false;
export function loadFonts() {
  if (started || typeof document === 'undefined') return;
  started = true;
  const handle = delayRender('Loading SF Pro');
  const faces = [
    new FontFace('SF Pro', `url(${staticFile('fonts/SFNS.ttf')})`, {weight: '1 1000'}),
    new FontFace('SF Pro Rounded', `url(${staticFile('fonts/SFNSRounded.ttf')})`, {weight: '1 1000'}),
  ];
  Promise.all(faces.map((f) => f.load()))
    .then((loaded) => {
      loaded.forEach((f) => document.fonts.add(f));
      continueRender(handle);
    })
    .catch((e) => {
      console.error('Fonts missing: run scripts/prepare-fonts.sh', e);
      continueRender(handle);
    });
}
