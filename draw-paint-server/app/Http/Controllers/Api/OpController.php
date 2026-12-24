<?php

namespace App\Http\Controllers\Api;

use App\Collab\OpLog;
use App\Http\Controllers\Controller;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Gate;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

class OpController extends Controller
{
    public function __construct(private OpLog $log) {}

    /** GET ?after=<seq>&limit=<n>&page_id=<id> */
    public function index(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'after' => ['sometimes', 'integer', 'min:0'],
            'limit' => ['sometimes', 'integer', 'min:1', 'max:'.config('collab.ops.max_page_size')],
            'page_id' => ['sometimes', 'string', 'max:26'],
        ]);

        return response()->json($this->log->since(
            $notebook,
            (int) ($data['after'] ?? 0),
            (int) ($data['limit'] ?? config('collab.ops.page_size')),
            $data['page_id'] ?? null,
        ));
    }

    /**
     * POST { ops: [{ client_op_id, type, page_id?, payload? }, ...] }
     * Send the X-Socket-ID header so your own socket does not get an echo.
     */
    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'ops' => ['required', 'array', 'min:1', 'max:'.config('collab.ops.max_batch')],
            'ops.*.client_op_id' => ['required', 'string', 'max:64'],
            'ops.*.type' => ['required', 'string', Rule::in(config('collab.ops.types'))],
            'ops.*.page_id' => ['sometimes', 'nullable', 'string', 'size:26'],
            'ops.*.payload' => ['sometimes', 'nullable', 'array'],
        ]);

        $max = config('collab.ops.max_payload_bytes');
        foreach ($data['ops'] as $i => $op) {
            if (isset($op['payload']) && strlen(json_encode($op['payload'])) > $max) {
                throw ValidationException::withMessages([
                    "ops.$i.payload" => ["Data operasi terlalu besar (maks {$max} byte). Pecah goresan atau unggah sebagai aset."],
                ]);
            }
        }

        $result = $this->log->append($notebook, $request->user(), $data['ops']);
        // At most one write per member per minute, not one per batch.
        $notebook->members()->where('user_id', $request->user()->id)
            ->where(fn ($q) => $q->whereNull('last_active_at')->orWhere('last_active_at', '<', now()->subMinute()))
            ->update(['last_active_at' => now()]);

        $created = collect($result['results'])->contains(fn ($r) => $r['seq'] !== null && ! $r['duplicate']);

        return response()->json($result, $created ? 201 : 200);
    }
}
