<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\RecordingResource;
use App\Models\Notebook;
use App\Models\Recording;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;

/**
 * Audio recordings synced to handwriting. Each mark says "this stroke on
 * this page was written t ms into the recording", so tapping writing seeks
 * the audio.
 */
class RecordingController extends Controller
{
    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);

        return RecordingResource::collection($notebook->recordings()->orderBy('created_at')->get());
    }

    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'title' => ['required', 'string', 'max:120'],
            'client_ref' => ['sometimes', 'nullable', 'string', 'max:64'],
            'started_at' => ['sometimes', 'nullable', 'date'],
            'duration_ms' => ['sometimes', 'integer', 'min:0'],
            'asset_id' => ['sometimes', 'nullable', 'string', 'size:26'],
            'marks' => ['sometimes', 'array', 'max:'.config('collab.limits.marks_per_recording')],
            ...$this->markRules('marks'),
        ]);
        $this->checkAsset($notebook, $data['asset_id'] ?? null);

        if (! empty($data['client_ref'])) {
            $existing = $notebook->recordings()->where('client_ref', $data['client_ref'])->first();
            if ($existing) {
                return (new RecordingResource($existing))->response();
            }
        }

        $recording = $notebook->recordings()->create([
            'title' => $data['title'],
            'client_ref' => $data['client_ref'] ?? null,
            'started_at' => $data['started_at'] ?? null,
            'duration_ms' => $data['duration_ms'] ?? 0,
            'asset_id' => $data['asset_id'] ?? null,
            'marks' => $data['marks'] ?? [],
            'created_by' => $request->user()->id,
        ]);

        Activity::log($notebook, $request->user(), 'recording.created', ['recording_id' => $recording->id]);
        Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $recording->id], $request->user());

        return (new RecordingResource($recording))->response()->setStatusCode(201);
    }

    public function show(Request $request, Notebook $notebook, Recording $recording): RecordingResource
    {
        Gate::authorize('view', $notebook);

        return new RecordingResource($recording);
    }

    public function update(Request $request, Notebook $notebook, Recording $recording): RecordingResource
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'title' => ['sometimes', 'string', 'max:120'],
            'duration_ms' => ['sometimes', 'integer', 'min:0'],
            'asset_id' => ['sometimes', 'nullable', 'string', 'size:26'],
        ]);
        $this->checkAsset($notebook, $data['asset_id'] ?? null);
        $recording->update($data);
        Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $recording->id], $request->user());

        return new RecordingResource($recording);
    }

    /**
     * Store the speech transcript a device made for this recording. The newest transcript
     * (by `updated_at`, ms) wins, so one member can transcribe for the whole group.
     */
    public function transcript(Request $request, Notebook $notebook, Recording $recording): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'updated_at' => ['required', 'integer', 'min:0'],
            'language' => ['required', 'string', 'max:16'],
            'segments' => ['present', 'array', 'max:'.config('collab.limits.transcript_segments')],
            'segments.*.start_ms' => ['required', 'integer', 'min:0'],
            'segments.*.end_ms' => ['required', 'integer', 'min:0'],
            'segments.*.text' => ['required', 'string', 'max:2000'],
        ]);

        /** @var array{updated_at: int, language: string, segments: list<array{start_ms: int, end_ms: int, text: string}>} $stored */
        $stored = DB::transaction(function () use ($recording, $data): array {
            $locked = Recording::whereKey($recording->id)->lockForUpdate()->first();
            $current = $locked->transcript;
            if ($current !== null && (int) ($current['updated_at'] ?? 0) >= $data['updated_at']) {
                return $current;
            }
            $locked->transcript = $data;
            $locked->save();

            return $data;
        });

        if ($stored === $data) {
            Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $recording->id], $request->user());
        }

        return response()->json(['transcript_updated_at' => $stored['updated_at']]);
    }

    /** Append marks while recording; safe to call every few seconds. */
    public function appendMarks(Request $request, Notebook $notebook, Recording $recording): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'marks' => ['required', 'array', 'min:1', 'max:5000'],
            ...$this->markRules('marks'),
            'duration_ms' => ['sometimes', 'integer', 'min:0'],
        ]);

        $count = DB::transaction(function () use ($recording, $data) {
            $locked = Recording::whereKey($recording->id)->lockForUpdate()->first();
            $marks = array_merge($locked->marks ?? [], $data['marks']);
            abort_if(count($marks) > config('collab.limits.marks_per_recording'), 422, 'Batas jumlah tanda rekaman tercapai.');
            $locked->marks = $marks;
            if (isset($data['duration_ms'])) {
                $locked->duration_ms = max($locked->duration_ms, $data['duration_ms']);
            }
            $locked->save();

            return count($marks);
        });
        Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $recording->id], $request->user());

        return response()->json(['marks_count' => $count]);
    }

    /**
     * Appends an audio piece while the recording is still running, so members can listen
     * along. Pieces are consecutive bytes of one file; clients join them in order.
     */
    public function appendSegment(Request $request, Notebook $notebook, Recording $recording): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'asset_id' => ['required', 'string', 'size:26'],
            'index' => ['required', 'integer', 'min:0'],
            'duration_ms' => ['sometimes', 'integer', 'min:0'],
        ]);
        $this->checkAsset($notebook, $data['asset_id']);

        $segments = DB::transaction(function () use ($recording, $data) {
            $locked = Recording::whereKey($recording->id)->lockForUpdate()->first();
            $segments = $locked->segments ?? [];
            abort_if($data['index'] > count($segments), 422, 'Potongan sebelumnya belum terkirim.');
            if ($data['index'] === count($segments)) {
                $segments[] = $data['asset_id'];
            } else {
                abort_if($segments[$data['index']] !== $data['asset_id'], 409, 'Potongan ini sudah berisi audio lain.');
            }
            $locked->segments = $segments;
            if (isset($data['duration_ms'])) {
                $locked->duration_ms = max($locked->duration_ms, $data['duration_ms']);
            }
            $locked->save();

            return $segments;
        });
        Realtime::notebook($notebook, 'recording.changed', ['recording_id' => $recording->id], $request->user());

        return response()->json(['segments' => $segments]);
    }

    public function destroy(Request $request, Notebook $notebook, Recording $recording): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $recording->delete();
        Activity::log($notebook, $request->user(), 'recording.deleted', ['recording_id' => $recording->id]);
        Realtime::notebook($notebook, 'recording.deleted', ['recording_id' => $recording->id], $request->user());

        return response()->json(['message' => 'Rekaman dihapus.']);
    }

    private function markRules(string $key): array
    {
        return [
            "$key.*.page_id" => ['required', 'string', 'size:26'],
            "$key.*.t" => ['required', 'integer', 'min:0'],
            "$key.*.bounds" => ['sometimes', 'array', 'size:4'],
            "$key.*.bounds.*" => ['numeric'],
            "$key.*.op_seq" => ['sometimes', 'integer', 'min:0'],
        ];
    }

    private function checkAsset(Notebook $notebook, ?string $assetId): void
    {
        if ($assetId === null) {
            return;
        }
        $kind = $notebook->assets()->whereKey($assetId)->value('kind');
        abort_if($kind === null, 422, 'Aset rekaman tidak ditemukan di buku ini.');
        abort_if($kind !== 'audio', 422, 'Aset rekaman harus berjenis audio.');
    }
}
