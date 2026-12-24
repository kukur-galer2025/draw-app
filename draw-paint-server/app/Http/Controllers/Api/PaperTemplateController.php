<?php

namespace App\Http\Controllers\Api;

use App\Collab\AssetStore;
use App\Http\Controllers\Controller;
use App\Models\PaperTemplate;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Storage;
use Symfony\Component\HttpFoundation\Response;

/** A user's own paper templates, shared between their devices. */
class PaperTemplateController extends Controller
{
    public const MAX_PER_USER = 100;

    public function __construct(private AssetStore $store) {}

    /** Templates plus the ids deleted on any device. */
    public function index(Request $request): JsonResponse
    {
        [$deleted, $templates] = $request->user()->paperTemplates()->withTrashed()->oldest('id')->get()
            ->partition(fn (PaperTemplate $t) => $t->trashed());

        return response()->json([
            'data' => $templates->map($this->payload(...))->values(),
            'deleted' => $deleted->pluck('client_id')->values(),
        ]);
    }

    /** Idempotent: sending the same id again returns the stored template. */
    public function store(Request $request): JsonResponse
    {
        $data = $request->validate([
            'id' => ['required', 'string', 'max:64', 'regex:/^tpl_[A-Za-z0-9-]+$/'],
            'name' => ['required', 'string', 'max:60'],
            'paper' => ['required', 'json', 'max:2000'],
            'created_at' => ['required', 'integer', 'min:0'],
            'file' => ['required', 'file', 'max:'.config('collab.assets.direct_max_kb')],
        ]);
        $user = $request->user();
        $existing = $user->paperTemplates()->withTrashed()->where('client_id', $data['id'])->first();
        if ($existing) {
            abort_if($existing->trashed(), 410, 'Template ini sudah dihapus di perangkat lain.');

            return response()->json(['data' => $this->payload($existing)]);
        }
        abort_if($user->paperTemplates()->count() >= self::MAX_PER_USER, 422, 'Batas jumlah template tercapai.');

        $file = $request->file('file');
        $mime = $this->store->sniff($file->getRealPath());
        $this->store->checkType('image', $mime);
        $disk = config('collab.assets.disk');
        $path = $file->storeAs(PaperTemplate::folderFor($user), $data['id'], ['disk' => $disk]);
        abort_if($path === false, 500, 'Template gagal disimpan.');

        $template = $user->paperTemplates()->create([
            'client_id' => $data['id'],
            'name' => $data['name'],
            'paper' => json_decode($data['paper'], true),
            'disk' => $disk,
            'path' => $path,
            'mime' => $mime,
            'made_at' => $data['created_at'],
        ]);

        return response()->json(['data' => $this->payload($template)], 201);
    }

    public function image(Request $request, string $template): Response
    {
        $row = $request->user()->paperTemplates()->where('client_id', $template)->firstOrFail();
        $disk = Storage::disk($row->disk);
        if (config("filesystems.disks.{$row->disk}.driver") !== 'local') {
            return redirect()->away($disk->temporaryUrl($row->path, now()->addMinutes(config('collab.assets.url_minutes'))));
        }
        abort_unless($disk->exists($row->path), 404, 'Gambar template hilang dari penyimpanan.');

        return response()->file($disk->path($row->path), ['Content-Type' => $row->mime]);
    }

    public function destroy(Request $request, string $template): JsonResponse
    {
        $row = $request->user()->paperTemplates()->withTrashed()->where('client_id', $template)->firstOrFail();
        if (! $row->trashed()) {
            Storage::disk($row->disk)->delete($row->path);
            $row->delete();
        }

        return response()->json(['message' => 'Template dihapus.']);
    }

    /**
     * @return array{id: string, name: string, paper: array<string, mixed>, created_at: int}
     */
    private function payload(PaperTemplate $t): array
    {
        return ['id' => $t->client_id, 'name' => $t->name, 'paper' => $t->paper, 'created_at' => $t->made_at];
    }
}
