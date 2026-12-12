import { execFileSync } from 'node:child_process'
export const movie = {
  Id: 'm1',
  Name: 'River',
  Type: 'Movie',
  MediaType: 'Video',
  Container: 'mp4',
  RunTimeTicks: 60e7,
  Overview: 'A river journey.',
  ProductionYear: 2026,
  ImageTags: { Primary: 'one' },
  BackdropImageTags: ['two'],
  UserData: { Key: '1', PlaybackPositionTicks: 7e7 },
}
export const library = { Id: 'lib', Name: 'Cinema', Type: 'CollectionFolder', CollectionType: 'movies' }
export const source = {
  Id: 'v1',
  Container: 'mp4',
  SupportsDirectPlay: true,
  MediaStreams: [
    { Index: 0, Type: 'Video', Codec: 'h264' },
    { Index: 1, Type: 'Audio', Codec: 'aac', Language: 'eng' },
  ],
}
export const clip = execFileSync(
  'ffmpeg',
  [
    '-v',
    'error',
    '-f',
    'lavfi',
    '-i',
    'testsrc2=s=160x90:r=8:d=60',
    '-threads',
    '1',
    '-c:v',
    'libx264',
    '-preset',
    'veryfast',
    '-movflags',
    'frag_keyframe+empty_moov',
    '-g',
    '8',
    '-f',
    'mp4',
    '-',
  ],
  { maxBuffer: 4e6 },
)
