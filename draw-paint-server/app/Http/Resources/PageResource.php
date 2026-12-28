<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class PageResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'position' => (int) $this->position,
            'paper' => $this->paper,
            'client_ref' => $this->client_ref,
            'turned' => $this->turned ?? [],
            'snapshot' => $this->snapshot_asset_id ? [
                'asset_id' => $this->snapshot_asset_id,
                'seq' => (int) $this->snapshot_seq,
            ] : null,
            'ops_floor' => (int) $this->ops_floor,
            'preview' => $this->preview,
            'created_by' => $this->created_by,
            'created_at' => $this->created_at?->toIso8601String(),
            'updated_at' => $this->updated_at?->toIso8601String(),
        ];
    }
}
