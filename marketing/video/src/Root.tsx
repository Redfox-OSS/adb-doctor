import React from 'react';
import {Composition} from 'remotion';
import {Film} from './Film';
import {DURATION, FPS} from './timeline';

export const Root: React.FC = () => (
  <>
    <Composition id="Doctor" component={Film} durationInFrames={Math.round(DURATION * FPS)} fps={FPS} width={1920} height={1080} defaultProps={{layout: 'wide' as const}} />
    <Composition id="DoctorSquare" component={Film} durationInFrames={Math.round(DURATION * FPS)} fps={FPS} width={1080} height={1080} defaultProps={{layout: 'square' as const}} />
  </>
);
