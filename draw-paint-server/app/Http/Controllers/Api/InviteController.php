<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\Realtime;
use App\Enums\Role;
use App\Http\Controllers\Controller;
use App\Http\Resources\InviteResource;
use App\Http\Resources\NotebookResource;
use App\Models\Invite;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;
use Illuminate\Support\Str;
use Illuminate\Validation\Rule;

class InviteController extends Controller
{
    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('manage', $notebook);

        return InviteResource::collection($notebook->invites()->with('notebook')->latest()->get());
    }

    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('manage', $notebook);
        $data = $request->validate([
            'role' => ['required', Rule::in(Role::assignable())],
            'expires_in_days' => ['sometimes', 'nullable', 'integer', 'min:1', 'max:'.config('collab.invites.max_days')],
            'max_uses' => ['sometimes', 'nullable', 'integer', 'min:1', 'max:1000'],
        ]);
        abort_if(
            $notebook->invites()->whereNull('revoked_at')->count() >= config('collab.limits.invites_per_notebook'),
            422, 'Terlalu banyak link undangan aktif. Cabut yang lama dulu.'
        );

        $token = Str::random(32);
        $days = array_key_exists('expires_in_days', $data) ? $data['expires_in_days'] : config('collab.invites.default_days');
        $invite = $notebook->invites()->create([
            'token_hash' => Invite::hashToken($token),
            'token_hint' => substr($token, 0, 4),
            'role' => $data['role'],
            'created_by' => $request->user()->id,
            'expires_at' => $days ? now()->addDays($days) : null,
            'max_uses' => $data['max_uses'] ?? null,
        ]);
        Activity::log($notebook, $request->user(), 'invite.created', ['invite_id' => $invite->id, 'role' => $data['role']]);

        $resource = new InviteResource($invite);
        $resource->token = $token;

        return $resource->response()->setStatusCode(201);
    }

    public function destroy(Request $request, Notebook $notebook, Invite $invite): JsonResponse
    {
        Gate::authorize('manage', $notebook);
        $invite->update(['revoked_at' => now()]);
        Activity::log($notebook, $request->user(), 'invite.revoked', ['invite_id' => $invite->id]);

        return response()->json(['message' => 'Link undangan dicabut.']);
    }

    /** Public: what the invite is for, so the app can ask "join X as editor?". */
    public function preview(string $token): JsonResponse
    {
        $invite = Invite::findByToken($token);
        abort_if(! $invite, 404, 'Undangan tidak ditemukan.');
        $invite->load('notebook.owner');

        return response()->json([
            'status' => $invite->problem() ?? 'active',
            'role' => $invite->role->value,
            'notebook' => $invite->notebook ? [
                'id' => $invite->notebook->id,
                'title' => $invite->notebook->title,
                'owner_name' => $invite->notebook->owner?->name,
                'members_count' => $invite->notebook->members()->count(),
            ] : null,
            'expires_at' => $invite->expires_at?->toIso8601String(),
        ]);
    }

    public function accept(Request $request, string $token): JsonResponse
    {
        $user = $request->user();

        $result = DB::transaction(function () use ($token, $user) {
            $invite = Invite::where('token_hash', Invite::hashToken($token))->lockForUpdate()->first();
            abort_if(! $invite, 404, 'Undangan tidak ditemukan.');
            $problem = $invite->problem();
            abort_if($problem !== null, 410, match ($problem) {
                'revoked' => 'Link undangan sudah dicabut.',
                'expired' => 'Link undangan sudah kedaluwarsa.',
                'used_up' => 'Link undangan sudah mencapai batas pemakaian.',
                default => 'Buku ini sudah tidak ada.',
            });

            $notebook = $invite->notebook;
            $current = $notebook->roleOf($user);
            if ($current && $current->atLeast($invite->role)) {
                // Already a member with the same or a better role: nothing to do.
                return [$notebook, false, $current];
            }
            if (! $current) {
                abort_if(
                    $notebook->members()->count() >= config('collab.limits.members_per_notebook'),
                    422, 'Buku ini sudah mencapai batas anggota.'
                );
            }
            $notebook->addMember($user, $invite->role, $invite->creator);
            $invite->increment('uses');

            return [$notebook, true, $invite->role];
        });

        [$notebook, $changed, $role] = $result;
        if ($changed) {
            Activity::log($notebook, $user, 'member.joined', ['role' => $role->value]);
            Realtime::notebook($notebook, 'member.joined', ['user_id' => $user->id, 'role' => $role->value], $user);
        }
        $notebook->forgetRoles();

        return response()->json([
            'joined' => $changed,
            'role' => $role->value,
            'notebook' => (new NotebookResource($notebook->load('owner')->loadCount(['members', 'pages'])))->toArray($request),
        ], $changed ? 201 : 200);
    }
}
