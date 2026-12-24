<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;

/**
 * Study tapes: each member's own boxes covering parts of a page. Only synced between the same
 * user's devices; the newest `updated_at` wins.
 */
class TapeController extends Controller
{
    public const MAX_TAPES = 2000;

    public function show(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $member = $notebook->members()->where('user_id', $request->user()->id)->firstOrFail();

        return response()->json($this->payload($member->tapes, (int) $member->tapes_updated_at));
    }

    public function update(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'tapes' => ['present', 'array', 'max:'.self::MAX_TAPES],
            'tapes.*.id' => ['required', 'string', 'max:64'],
            'tapes.*.page' => ['required', 'string', 'max:64'],
            'tapes.*.l' => ['required', 'numeric'],
            'tapes.*.t' => ['required', 'numeric'],
            'tapes.*.r' => ['required', 'numeric', 'gt:tapes.*.l'],
            'tapes.*.b' => ['required', 'numeric', 'gt:tapes.*.t'],
            'tapes.*.color' => ['required', 'integer'],
            'updated_at' => ['required', 'integer', 'min:0'],
        ]);

        [$tapes, $at] = DB::transaction(function () use ($notebook, $request, $data) {
            $member = $notebook->members()->where('user_id', $request->user()->id)->lockForUpdate()->firstOrFail();
            if ((int) $member->tapes_updated_at > $data['updated_at']) {
                return [$member->tapes, (int) $member->tapes_updated_at];
            }
            $member->tapes = array_map(fn (array $t) => [
                'id' => $t['id'],
                'page' => $t['page'],
                'l' => (float) $t['l'],
                't' => (float) $t['t'],
                'r' => (float) $t['r'],
                'b' => (float) $t['b'],
                'color' => (int) $t['color'],
            ], $data['tapes']);
            $member->tapes_updated_at = $data['updated_at'];
            $member->save();

            return [$member->tapes, (int) $member->tapes_updated_at];
        });

        return response()->json($this->payload($tapes, $at));
    }

    /**
     * @param  array<int, array<string, mixed>>|null  $tapes
     * @return array{tapes: array<int, array<string, mixed>>, updated_at: int}
     */
    private function payload(?array $tapes, int $at): array
    {
        return ['tapes' => $tapes ?? [], 'updated_at' => $at];
    }
}
