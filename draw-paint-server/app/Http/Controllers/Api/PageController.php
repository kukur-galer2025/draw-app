<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\AssetUsage;
use App\Collab\PageTurn;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\PageResource;
use App\Models\Notebook;
use App\Models\Page;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;
use Illuminate\Validation\Rule;

class PageController extends Controller
{
    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);

        return PageResource::collection($notebook->pages()->get());
    }

    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'position' => ['sometimes', 'integer', 'min:0'],
            'paper' => ['sometimes', 'nullable', 'array'],
            'client_ref' => ['sometimes', 'nullable', 'string', 'max:64'],
            'turned' => ['sometimes', 'array'],
            'turned.from' => ['required_with:turned', 'string', 'size:26'],
            'turned.turn' => ['required_with:turned', 'integer', Rule::in([0, 90, 180, 270])],
            'turned.width' => ['required_with:turned', 'integer', 'min:1', 'max:200000'],
            'turned.height' => ['required_with:turned', 'integer', 'min:1', 'max:200000'],
        ]);

        if (! empty($data['client_ref'])) {
            $existing = Page::withTrashed()->where('notebook_id', $notebook->id)->where('client_ref', $data['client_ref'])->first();
            if ($existing) {
                return (new PageResource($existing))->response();
            }
        }

        [$page, $moved] = DB::transaction(function () use ($notebook, $data, $request): array {
            Notebook::whereKey($notebook->id)->lockForUpdate()->first();
            $count = $notebook->pages()->count();
            abort_if($count >= config('collab.limits.pages_per_notebook'), 422, 'Batas jumlah halaman tercapai.');
            $position = min($data['position'] ?? $count, $count);
            $notebook->pages()->where('position', '>=', $position)->increment('position');

            $page = $notebook->pages()->create([
                'position' => $position,
                'paper' => $data['paper'] ?? null,
                'client_ref' => $data['client_ref'] ?? null,
                'created_by' => $request->user()->id,
            ]);

            return [$page, isset($data['turned']) ? PageTurn::follow($notebook, $page, $data['turned']) : ['comments' => [], 'recordings' => []]];
        });

        Activity::log($notebook, $request->user(), 'page.created', ['page_id' => $page->id, 'position' => $page->position]);
        $this->announce($notebook, $request);
        if ($moved['comments']) {
            Realtime::notebook($notebook, 'comment.changed', ['comment_id' => $moved['comments'][0], 'page_id' => $page->id, 'deleted' => false], $request->user());
        }
        foreach ($moved['recordings'] as $id) {
            Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $id], $request->user());
        }

        return (new PageResource($page))->response()->setStatusCode(201);
    }

    public function update(Request $request, Notebook $notebook, Page $page): PageResource
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate(['paper' => ['present', 'nullable', 'array']]);
        $page->update($data);
        $this->announce($notebook, $request);

        return new PageResource($page);
    }

    /**
     * Replace the page's rendered image for the web viewer. The previous image is deleted
     * when nothing else uses it. An older render (by `updated_at`, ms) never replaces a newer one.
     * A whiteboard sends only its written part: `left` and `top` say where that part starts, in page pixels.
     * Optional `text` (lines `{t, b: [l, t, r, b]}` in page pixels) makes the page searchable
     * in the viewer; it is stored with the render it came with. The browser editor cannot read handwriting,
     * so it sends `keep_text`: the stored lines stay and only typed lines that are new are added.
     */
    public function preview(Request $request, Notebook $notebook, Page $page): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'asset_id' => ['required', 'string', 'size:26'],
            'width' => ['required', 'integer', 'min:1', 'max:200000'],
            'height' => ['required', 'integer', 'min:1', 'max:200000'],
            'left' => ['sometimes', 'integer', 'between:-100000,100000'],
            'top' => ['sometimes', 'integer', 'between:-100000,100000'],
            'updated_at' => ['required', 'integer', 'min:0'],
            'text' => ['sometimes', 'array', 'max:'.config('collab.limits.page_text_lines')],
            'text.*.t' => ['required', 'string', 'max:1000'],
            'text.*.b' => ['sometimes', 'array', 'size:4'],
            'text.*.b.*' => ['numeric'],
            'keep_text' => ['sometimes', 'boolean'],
        ]);
        $keepText = (bool) ($data['keep_text'] ?? false);
        $text = array_key_exists('text', $data)
            ? array_map(fn (array $line): array => ['t' => $line['t'], 'b' => $line['b'] ?? null], $data['text'])
            : null;
        unset($data['text'], $data['keep_text']);
        $asset = $notebook->assets()->whereKey($data['asset_id'])->first();
        abort_if(! $asset, 422, 'Aset pratinjau tidak ditemukan di buku ini.');
        abort_if($asset->kind !== 'thumbnail', 422, 'Aset harus berjenis thumbnail.');

        /** @var array{0: array<string, int|string>, 1: bool, 2: string|null} $result */
        $result = DB::transaction(function () use ($page, $data, $text, $keepText): array {
            $locked = Page::whereKey($page->id)->lockForUpdate()->first();
            $current = $locked->preview;
            if ($current !== null && (int) ($current['updated_at'] ?? 0) > $data['updated_at']) {
                return [$current, false, null];
            }
            $lines = $keepText ? $this->withNewLines($locked->text ?? [], $text ?? []) : $text;
            $locked->forceFill(['preview' => $data, 'text' => $lines ?: null])->save();

            return [$data, true, $current['asset_id'] ?? null];
        });
        [$preview, $stored, $previous] = $result;

        if ($stored) {
            if ($previous !== null && $previous !== $preview['asset_id']) {
                AssetUsage::releaseIfUnused($notebook, $previous);
            }
            Realtime::notebook($notebook, 'page.preview', ['page_id' => $page->id, 'preview' => $preview], $request->user());
        }

        return response()->json(['preview' => $preview]);
    }

    /**
     * @param  list<array{t: string, b: list<int|float>|null}>  $stored
     * @param  list<array{t: string, b: list<int|float>|null}>  $typed
     * @return list<array{t: string, b: list<int|float>|null}>
     */
    private function withNewLines(array $stored, array $typed): array
    {
        $known = array_column($stored, 't', 't');
        $new = array_filter($typed, fn (array $line): bool => ! isset($known[$line['t']]));

        return array_slice([...$stored, ...array_values($new)], 0, config('collab.limits.page_text_lines'));
    }

    /** Set the full page order in one call: { "order": [pageId, pageId, ...] }. */
    public function reorder(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('edit', $notebook);
        $order = $request->validate([
            'order' => ['required', 'array', 'min:1'],
            'order.*' => ['required', 'string', 'distinct'],
        ])['order'];

        DB::transaction(function () use ($notebook, $order) {
            Notebook::whereKey($notebook->id)->lockForUpdate()->first();
            $ids = $notebook->pages()->pluck('id')->all();
            abort_if(count($ids) !== count($order) || array_diff($ids, $order), 422, 'Urutan harus berisi semua halaman tepat satu kali.');
            foreach ($order as $i => $id) {
                Page::whereKey($id)->update(['position' => $i]);
            }
        });

        Activity::log($notebook, $request->user(), 'page.reordered');
        $this->announce($notebook, $request);

        return PageResource::collection($notebook->pages()->get());
    }

    public function destroy(Request $request, Notebook $notebook, Page $page): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        abort_if($notebook->pages()->count() <= 1, 422, 'Buku harus punya minimal satu halaman.');

        DB::transaction(function () use ($notebook, $page) {
            $page->delete();
            $notebook->pages()->where('position', '>', $page->position)->decrement('position');
        });

        Activity::log($notebook, $request->user(), 'page.deleted', ['page_id' => $page->id]);
        $this->announce($notebook, $request);

        return response()->json(['message' => 'Halaman dihapus.']);
    }

    public function restore(Request $request, Notebook $notebook, string $page): PageResource
    {
        Gate::authorize('edit', $notebook);
        $model = Page::onlyTrashed()->where('notebook_id', $notebook->id)->findOrFail($page);

        DB::transaction(function () use ($notebook, $model) {
            $position = min($model->position, $notebook->pages()->count());
            $notebook->pages()->where('position', '>=', $position)->increment('position');
            $model->restore();
            $model->update(['position' => $position]);
        });

        Activity::log($notebook, $request->user(), 'page.restored', ['page_id' => $model->id]);
        $this->announce($notebook, $request);

        return new PageResource($model);
    }

    private function announce(Notebook $notebook, Request $request): void
    {
        $notebook->touch();
        Realtime::notebook($notebook, 'pages.changed', [
            'pages' => $notebook->pages()->get(['id', 'position'])->map(fn ($p) => ['id' => $p->id, 'position' => $p->position])->all(),
        ], $request->user());
    }
}
