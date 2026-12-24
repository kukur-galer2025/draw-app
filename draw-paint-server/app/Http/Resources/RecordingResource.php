<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class RecordingResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'title' => $this->title,
            'asset_id' => $this->asset_id,
            'segments' => $this->segments ?? [],
            'transcript_updated_at' => $this->transcript['updated_at'] ?? null,
            'transcript' => $this->when($request->routeIs('*.recordings.show'), fn () => $this->transcript),
            'duration_ms' => (int) $this->duration_ms,
            'started_at' => $this->started_at?->toIso8601String(),
            'marks_count' => count($this->marks ?? []),
            'marks' => $this->when($request->boolean('with_marks') || $request->routeIs('*.recordings.show'), fn () => $this->marks ?? []),
            'client_ref' => $this->client_ref,
            'created_by' => $this->created_by,
            'created_at' => $this->created_at?->toIso8601String(),
            'updated_at' => $this->updated_at?->toIso8601String(),
        ];
    }
}
