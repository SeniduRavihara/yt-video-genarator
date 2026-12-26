This is a [Next.js](https://nextjs.org) project bootstrapped with [`create-next-app`](https://nextjs.org/docs/app/api-reference/cli/create-next-app).

## Getting Started

First, run the development server:

```bash
npm run dev
# or
yarn dev
# or
pnpm dev
# or
bun dev
```

Open [http://localhost:3000](http://localhost:3000) with your browser to see the result.

You can start editing the page by modifying `app/page.tsx`. The page auto-updates as you edit the file.

This project uses [`next/font`](https://nextjs.org/docs/app/building-your-application/optimizing/fonts) to automatically optimize and load [Geist](https://vercel.com/font), a new font family for Vercel.

## Learn More

To learn more about Next.js, take a look at the following resources:

- [Next.js Documentation](https://nextjs.org/docs) - learn about Next.js features and API.
- [Learn Next.js](https://nextjs.org/learn) - an interactive Next.js tutorial.

You can check out [the Next.js GitHub repository](https://github.com/vercel/next.js) - your feedback and contributions are welcome!

## Deploy on Vercel

The easiest way to deploy your Next.js app is to use the [Vercel Platform](https://vercel.com/new?utm_medium=default-template&filter=next.js&utm_source=create-next-app&utm_campaign=create-next-app-readme) from the creators of Next.js.

Check out our [Next.js deployment documentation](https://nextjs.org/docs/app/building-your-application/deploying) for more details.

## Native video export

The Export button renders styled story image sections through **native FFmpeg on the Next.js server**. It does not record the screen/canvas or wait for playback. Canvas is used for preview and preparing static artwork; export runs at the machine's available speed.

- Install FFmpeg on the machine running `npm run dev` / `npm start`, with a working H.264 encoder. The app probes Intel Quick Sync and VAAPI on Linux, Quick Sync on Windows, NVENC, and VideoToolbox on macOS, then falls back to libx264 or OpenH264. Linux GPU rendering requires a working VAAPI driver and access to `/dev/dri/renderD*` for the server process (including device passthrough in containers). Probes exercise the actual resolution and GPU upload path, with a ten-second timeout per candidate. If a selected GPU fails during export, all sections restart using a CPU encoder. The export panel shows the active encoder.
- Set `FFMPEG_PATH=/absolute/path/to/ffmpeg` if FFmpeg is not on PATH.
- Output is portrait 720p or 1080p, 30 FPS, H.264 MP4, with AAC audio when supplied.
- Duration follows the story's scroll speed. Short audio loops until the video ends; longer audio is trimmed to the story duration.
- Export progress streams to the browser. Cancel, navigation away, or a disconnected response stops the FFmpeg process and cleans incomplete files.
- Completed files are stored under the OS temporary directory (`yt-video-renders`) for 30 minutes while the server stays running. Abrupt server shutdown may leave temporary files requiring cleanup.
- Limits: three-hour duration, 512 artwork sections, 256 MB of uploaded assets. Long stories use bounded image sections instead of a single giant canvas.

Use a persistent Node.js server with FFmpeg, writable temporary disk, and a proxy configured to allow large uploads and long, unbuffered streaming responses. Static hosting and short-lived serverless requests are unsuitable for this export route. For public multi-user deployment, add authentication and a render queue/resource limits. Video Studio's separate post-export editing still uses browser FFmpeg.

### Render integration checks

With Node 22.18+ and `ffmpeg` / `ffprobe` on PATH:

```bash
node --test tests/native-render.test.mjs
npx tsc --noEmit
```

The integration checks render a real MP4 and verify frame count, strip-boundary continuity, audio duration, cleanup, invalid inputs, cancellation, and missing FFmpeg.
