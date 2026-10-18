import { renderVideo, validateConfig } from '@/lib/native-render';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function POST(request: Request) {
  const origin = request.headers.get('origin');
  if (origin && origin !== new URL(request.url).origin) return Response.json({ error: 'Invalid origin.' }, { status: 403 });
  try {
    if (Number(request.headers.get('content-length')) > 256 * 1024 * 1024) throw new Error('Export assets exceed the 256 MB limit.');
    const form = await request.formData();
    const config = validateConfig(JSON.parse(String(form.get('config'))));
    const images = form.getAll('strip');
    const audio = form.get('audio');
    if (images.length !== config.strips.length || images.some(image => !(image instanceof File)) || (audio !== null && !(audio instanceof File))) {
      throw new Error('Missing export images or invalid audio.');
    }
    const files = images as File[];
    if (files.reduce((sum, file) => sum + file.size, audio instanceof File ? audio.size : 0) > 256 * 1024 * 1024) throw new Error('Export assets exceed the 256 MB limit.');
    const abort = new AbortController();
    const onAbort = () => abort.abort();
    request.signal.addEventListener('abort', onAbort, { once: true });
    if (request.signal.aborted) abort.abort();
    const encoder = new TextEncoder();
    const stream = new ReadableStream({
      start(controller) {
        const emit = (event: object) => {
          if (!abort.signal.aborted) controller.enqueue(encoder.encode(JSON.stringify(event) + '\n'));
        };
        emit({ progress: 0, stage: 'Starting FFmpeg' });
        void renderVideo(config, files, audio as File | null, abort.signal, emit)
          .catch(error => emit({ error: error instanceof Error ? error.message : 'Export failed.' }))
          .finally(() => {
            request.signal.removeEventListener('abort', onAbort);
            if (!abort.signal.aborted) controller.close();
          });
      },
      cancel() { abort.abort(); },
    });
    return new Response(stream, { headers: { 'Content-Type': 'application/x-ndjson', 'Cache-Control': 'no-store', 'X-Accel-Buffering': 'no' } });
  } catch (error) {
    return Response.json({ error: error instanceof Error ? error.message : 'Invalid export.' }, { status: 400 });
  }
}
