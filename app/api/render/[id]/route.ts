import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';
import { join } from 'node:path';
import { Readable } from 'node:stream';
import { renderRoot } from '@/lib/native-render';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(_request: Request, context: { params: Promise<{ id: string }> }) {
  const { id } = await context.params;
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(id)) return new Response('Not found', { status: 404 });
  const file = join(renderRoot, id, 'video.mp4');
  try {
    const info = await stat(file);
    return new Response(Readable.toWeb(createReadStream(file)) as ReadableStream<Uint8Array>, {
      headers: { 'Content-Type': 'video/mp4', 'Content-Length': String(info.size), 'Cache-Control': 'no-store', 'Content-Disposition': 'attachment; filename="story.mp4"' },
    });
  } catch {
    return new Response('Export expired. Please export again.', { status: 404 });
  }
}
