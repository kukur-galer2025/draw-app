<?php

namespace App\Http\Controllers\Api;

use App\Collab\OfficeConverter;
use App\Http\Controllers\Controller;
use App\Jobs\ConvertDocument;
use App\Models\Conversion;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;
use Illuminate\Validation\Rule;
use Symfony\Component\HttpFoundation\BinaryFileResponse;

/**
 * PowerPoint and Word to PDF, so lecture slides can be imported into a notebook:
 *   1. POST /conversions {extension, size}      -> id
 *   2. PUT  /conversions/{id}/content?offset=N   raw bytes in order; the last one starts the conversion
 *   3. GET  /conversions/{id}                   -> status until done or failed
 *   4. GET  /conversions/{id}/pdf, then DELETE /conversions/{id}
 */
class ConversionController extends Controller
{
    private const MAX_ACTIVE = 3;

    public function store(Request $request): JsonResponse
    {
        abort_unless(OfficeConverter::enabled(), 503, 'Impor PowerPoint dan Word belum aktif di server ini.');
        $data = $request->validate([
            'extension' => ['required', Rule::in(Conversion::EXTENSIONS)],
            'size' => ['required', 'integer', 'min:1', 'max:'.(config('collab.convert.max_mb') * 1024 * 1024)],
        ], ['size.max' => 'File terlalu besar. Maksimal '.config('collab.convert.max_mb').' MB.']);

        $mine = Conversion::where('user_id', $request->user()->id);
        // Uploads that stopped halfway must not block the next try.
        (clone $mine)->where('status', 'uploading')->where('updated_at', '<', now()->subMinutes(10))->get()->each->delete();
        abort_if((clone $mine)->whereIn('status', ['uploading', 'queued', 'running'])->count() >= self::MAX_ACTIVE, 429,
            'Masih ada dokumen lain yang sedang diubah. Tunggu sebentar lalu coba lagi.');

        $conversion = Conversion::create($data + ['user_id' => $request->user()->id, 'status' => 'uploading']);
        Conversion::disk()->put($conversion->sourcePath(), '');

        return response()->json($this->status($conversion), 201);
    }

    public function content(Request $request, Conversion $conversion): JsonResponse
    {
        $this->authorizeOwner($request, $conversion);
        $lock = Cache::lock('conversion:'.$conversion->id, 60);
        abort_unless($lock->get(), 409, 'Potongan sebelumnya masih diproses.');
        try {
            $conversion->refresh();
            $received = $conversion->received();
            $offset = $request->integer('offset');
            // A repeated chunk whose first answer got lost.
            if ($conversion->status !== 'uploading' || $offset < $received) {
                return response()->json($this->status($conversion));
            }
            $body = $request->getContent();
            abort_if($offset !== $received || $received + strlen($body) > $conversion->size, 422, 'Potongan file tidak cocok. Mulai dari awal.');
            abort_if($body === '' || strlen($body) > config('collab.assets.chunk_max_bytes'), 422, 'Ukuran potongan tidak valid.');

            $path = Conversion::disk()->path($conversion->sourcePath());
            file_put_contents($path, $body, FILE_APPEND);
            if ($received + strlen($body) === $conversion->size) {
                if ($problem = $this->problemWith($path, $conversion->extension)) {
                    $conversion->fail($problem);
                } else {
                    $conversion->update(['status' => 'queued']);
                    ConvertDocument::dispatch($conversion);
                    $conversion->refresh();
                }
            } else {
                $conversion->touch();
            }
        } finally {
            $lock->release();
        }

        return response()->json($this->status($conversion));
    }

    public function show(Request $request, Conversion $conversion): JsonResponse
    {
        $this->authorizeOwner($request, $conversion);

        return response()->json($this->status($conversion));
    }

    public function pdf(Request $request, Conversion $conversion): BinaryFileResponse
    {
        $this->authorizeOwner($request, $conversion);
        abort_unless($conversion->status === 'done' && Conversion::disk()->exists($conversion->pdfPath()), 404, 'PDF belum siap.');

        return response()->file(Conversion::disk()->path($conversion->pdfPath()), ['Content-Type' => 'application/pdf', 'Cache-Control' => 'private, no-store']);
    }

    public function destroy(Request $request, Conversion $conversion): JsonResponse
    {
        $this->authorizeOwner($request, $conversion);
        $conversion->delete();

        return response()->json(['message' => 'Dokumen dihapus dari server.']);
    }

    private function authorizeOwner(Request $request, Conversion $conversion): void
    {
        abort_unless($conversion->user_id === $request->user()->id, 404);
    }

    /** Renamed or password-protected files are recognised by their first bytes, before LibreOffice sees them. */
    private function problemWith(string $path, string $extension): ?string
    {
        $head = (string) file_get_contents($path, length: 8);
        $zip = str_starts_with($head, "PK\x03\x04");
        $ole = str_starts_with($head, "\xD0\xCF\x11\xE0");
        $modern = ! in_array($extension, ['ppt', 'doc'], true);

        return match (true) {
            $modern && $ole => 'Dokumen ini dikunci kata sandi. Buka kuncinya dulu lalu impor lagi.',
            $modern && ! $zip, ! $modern && ! $ole && ! $zip => 'File ini bukan dokumen PowerPoint atau Word yang utuh.',
            default => null,
        };
    }

    private function status(Conversion $c): array
    {
        return [
            'id' => $c->id,
            'status' => $c->status,
            'error' => $c->error,
            'size' => $c->size,
            'received' => $c->status === 'uploading' ? $c->received() : $c->size,
            // Others in front of this one; there is one worker.
            'ahead' => $c->status === 'queued' ? Conversion::whereIn('status', ['queued', 'running'])->where('id', '<', $c->id)->count() : 0,
        ];
    }
}
