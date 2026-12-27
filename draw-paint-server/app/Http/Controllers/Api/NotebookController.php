<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\Purger;
use App\Collab\Realtime;
use App\Enums\Role;
use App\Http\Controllers\Controller;
use App\Http\Resources\MemberResource;
use App\Http\Resources\NotebookResource;
use App\Http\Resources\PageResource;
use App\Http\Resources\RecordingResource;
use App\Models\Notebook;
use App\Models\NotebookMember;
use App\Models\Page;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;
use Illuminate\Validation\Rule;

class NotebookController extends Controller
{
    /** Notebooks the user can open (own and shared), newest activity first. */
    public function index(Request $request): AnonymousResourceCollection
    {
        $request->validate([
            'q' => ['sometimes', 'string', 'max:120'],
            'scope' => ['sometimes', Rule::in(['all', 'owned', 'shared'])],
            'per_page' => ['sometimes', 'integer', 'min:1', 'max:100'],
        ]);
        $user = $request->user();
        $scope = $request->input('scope', 'all');

        $query = Notebook::query()
            ->select('notebooks.*')
            ->whereIn('id', NotebookMember::select('notebook_id')->where('user_id', $user->id))
            ->when($scope === 'owned', fn ($q) => $q->where('owner_id', $user->id))
            ->when($scope === 'shared', fn ($q) => $q->where('owner_id', '!=', $user->id))
            ->when($request->filled('q'), fn ($q) => $q->where('title', 'like', '%'.addcslashes($request->input('q'), '%_\\').'%'))
            ->addSelect(['my_role' => NotebookMember::select('role')
                ->whereColumn('notebook_id', 'notebooks.id')
                ->where('user_id', $user->id)
                ->limit(1)])
            ->addSelect(['my_shelf' => NotebookMember::select('shelf')
                ->whereColumn('notebook_id', 'notebooks.id')
                ->where('user_id', $user->id)
                ->limit(1)])
            ->addSelect(['my_tapes_at' => NotebookMember::select('tapes_updated_at')
                ->whereColumn('notebook_id', 'notebooks.id')
                ->where('user_id', $user->id)
                ->limit(1)])
            ->addSelect(['my_study_version' => NotebookMember::select('study_version')
                ->whereColumn('notebook_id', 'notebooks.id')
                ->where('user_id', $user->id)
                ->limit(1)])
            ->addSelect(['first_preview' => Page::select('preview')
                ->whereColumn('notebook_id', 'notebooks.id')
                ->orderBy('position')
                ->limit(1)])
            ->with('owner')
            ->withCount(['members', 'pages'])
            ->orderByDesc('updated_at')
            ->orderByDesc('id');

        $page = $query->cursorPaginate($request->integer('per_page', 30));
        // One query for every role instead of one per notebook.
        $page->getCollection()->each(fn (Notebook $n) => $n->primeRole($user, $n->my_role));

        return NotebookResource::collection($page);
    }

    public function store(Request $request): JsonResponse
    {
        $data = $request->validate([
            'title' => ['required', 'string', 'max:120'],
            'paper' => ['sometimes', 'nullable', 'array'],
            'settings' => ['sometimes', 'nullable', 'array'],
            'client_ref' => ['sometimes', 'nullable', 'string', 'max:64'],
            'pages' => ['sometimes', 'integer', 'min:0', 'max:50'],
        ]);
        $user = $request->user();

        // Offline-created notebooks are retried with the same client_ref.
        if (! empty($data['client_ref'])) {
            $existing = $user->ownedNotebooks()->where('client_ref', $data['client_ref'])->first();
            if ($existing) {
                return (new NotebookResource($existing->load('owner')->loadCount(['members', 'pages'])))
                    ->response()->setStatusCode(200);
            }
            // Uploaded again after being removed from the cloud: the one in the trash stays there, this is a new notebook.
            $user->ownedNotebooks()->onlyTrashed()->where('client_ref', $data['client_ref'])->update(['client_ref' => null]);
        }

        abort_if(
            $user->ownedNotebooks()->count() >= config('collab.limits.notebooks_per_user'),
            422, 'Batas jumlah buku tercapai.'
        );

        $notebook = DB::transaction(function () use ($data, $user) {
            $notebook = Notebook::create([
                'owner_id' => $user->id,
                'title' => $data['title'],
                'paper' => $data['paper'] ?? null,
                'settings' => $data['settings'] ?? null,
                'client_ref' => $data['client_ref'] ?? null,
            ]);
            $notebook->addMember($user, Role::Owner);
            for ($i = 0; $i < ($data['pages'] ?? 1); $i++) {
                $notebook->pages()->create(['position' => $i, 'created_by' => $user->id]);
            }
            Activity::log($notebook, $user, 'notebook.created', ['title' => $notebook->title]);

            return $notebook;
        });

        return (new NotebookResource($notebook->load('owner')->loadCount(['members', 'pages'])))
            ->response()->setStatusCode(201);
    }

    public function show(Request $request, Notebook $notebook): NotebookResource
    {
        Gate::authorize('view', $notebook);

        return new NotebookResource($notebook->load('owner')->loadCount(['members', 'pages']));
    }

    /**
     * Everything a client needs to open a notebook in one request. Supports
     * ETag / If-None-Match so an unchanged notebook costs a 304.
     */
    public function sync(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);

        $pages = $notebook->pages()->get();
        $members = $notebook->members()->with('user')->get();
        $recordings = $notebook->recordings()->orderBy('created_at')->get();

        $etag = '"'.sha1(implode('|', [
            $notebook->head_seq, $notebook->version, $notebook->updated_at?->getTimestampMs(),
            $pages->max('updated_at')?->getTimestampMs(), $pages->count(),
            $members->max('updated_at')?->getTimestampMs(), $members->count(),
            $recordings->max('updated_at')?->getTimestampMs(), $recordings->count(),
            $notebook->roleOf($request->user())?->value,
        ])).'"';

        if ($request->header('If-None-Match') === $etag) {
            return response()->json(null, 304)->setEtag(trim($etag, '"'));
        }

        // Ops older than the oldest page snapshot are never needed.
        $minFloor = (int) ($pages->min('snapshot_seq') ?? 0);

        return response()->json([
            'notebook' => (new NotebookResource($notebook->load('owner')->loadCount(['members', 'pages'])))->toArray($request),
            'pages' => PageResource::collection($pages)->toArray($request),
            'members' => MemberResource::collection($members)->toArray($request),
            'recordings' => RecordingResource::collection($recordings)->toArray($request),
            'head_seq' => (int) $notebook->head_seq,
            'replay_from_seq' => $minFloor,
        ])->setEtag(trim($etag, '"'));
    }

    /** Metadata edit with optimistic concurrency: send the `version` you last saw. */
    public function update(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'title' => ['sometimes', 'string', 'max:120'],
            'paper' => ['sometimes', 'nullable', 'array'],
            'settings' => ['sometimes', 'nullable', 'array'],
            'version' => ['required', 'integer'],
        ]);

        $updated = Notebook::whereKey($notebook->id)
            ->where('version', $data['version'])
            ->update(array_merge(
                collect($data)->only(['title'])->all(),
                array_key_exists('paper', $data) ? ['paper' => json_encode($data['paper'])] : [],
                array_key_exists('settings', $data) ? ['settings' => json_encode($data['settings'])] : [],
                ['version' => DB::raw('version + 1'), 'updated_at' => now()],
            ));

        $fresh = $notebook->fresh()->load('owner')->loadCount(['members', 'pages']);
        if ($updated === 0) {
            return response()->json([
                'message' => 'Buku ini sudah diubah orang lain. Muat ulang lalu coba lagi.',
                'code' => 'version_conflict',
                'current' => (new NotebookResource($fresh))->toArray($request),
            ], 409);
        }

        Activity::log($fresh, $request->user(), 'notebook.updated', array_keys(collect($data)->except('version')->all()));
        Realtime::notebook($fresh, 'notebook.updated', ['version' => $fresh->version], $request->user());

        return (new NotebookResource($fresh))->response();
    }

    /**
     * Saves the caller's own shelf for this notebook. Devices send the time of the change
     * (`updated_at`, ms); an older change than the stored one is ignored.
     */
    public function updateShelf(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'favorite' => ['required', 'boolean'],
            'folder' => ['present', 'nullable', 'string', 'max:120'],
            'tags' => ['present', 'array', 'max:30'],
            'tags.*' => ['string', 'max:40'],
            // "rrggbb:PATTERN", or empty for the default. Older apps do not send it.
            'cover' => ['sometimes', 'nullable', 'string', 'max:40'],
            'updated_at' => ['required', 'integer', 'min:0'],
        ]);

        $shelf = DB::transaction(function () use ($notebook, $request, $data) {
            $member = $notebook->members()->where('user_id', $request->user()->id)->lockForUpdate()->firstOrFail();
            $current = $member->shelf;
            if ($current !== null && ($current['updated_at'] ?? 0) > $data['updated_at']) {
                return $current;
            }
            $member->shelf = [
                'favorite' => $data['favorite'],
                'folder' => $data['folder'] ?? '',
                'tags' => array_values(array_unique($data['tags'])),
                'cover' => (string) (array_key_exists('cover', $data) ? $data['cover'] : ($current['cover'] ?? '')),
                'updated_at' => $data['updated_at'],
            ];
            $member->save();

            return $member->shelf;
        });

        return response()->json(['shelf' => $shelf]);
    }

    /** Moves the notebook to the trash (restorable for collab.trash_days). */
    public function destroy(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('manage', $notebook);
        $notebook->delete();
        Activity::log($notebook, $request->user(), 'notebook.trashed');
        Realtime::notebook($notebook, 'notebook.deleted', [], $request->user());
        Realtime::members($notebook, 'notebook.deleted', ['notebook_id' => $notebook->id], $request->user()->id);

        return response()->json(['message' => 'Buku dipindahkan ke sampah.', 'purge_after_days' => config('collab.trash_days')]);
    }

    public function trash(Request $request): AnonymousResourceCollection
    {
        return NotebookResource::collection(
            $request->user()->ownedNotebooks()->onlyTrashed()->with('owner')->latest('deleted_at')->get()
        );
    }

    public function restore(Request $request, string $notebook): NotebookResource
    {
        $model = $request->user()->ownedNotebooks()->onlyTrashed()->findOrFail($notebook);
        $model->restore();
        Activity::log($model, $request->user(), 'notebook.restored');
        Realtime::members($model, 'notebook.restored', ['notebook_id' => $model->id], $request->user()->id);

        return new NotebookResource($model->load('owner')->loadCount(['members', 'pages']));
    }

    public function forceDestroy(Request $request, string $notebook): JsonResponse
    {
        $model = $request->user()->ownedNotebooks()->onlyTrashed()->findOrFail($notebook);
        app(Purger::class)->purge($model);

        return response()->json(['message' => 'Buku dihapus permanen.']);
    }

    public function leave(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $user = $request->user();
        abort_if($notebook->owner_id === $user->id, 422, 'Pemilik tidak bisa keluar. Serahkan kepemilikan dulu atau hapus bukunya.');

        $notebook->members()->where('user_id', $user->id)->delete();
        Activity::log($notebook, $user, 'member.left');
        Realtime::notebook($notebook, 'member.removed', ['user_id' => $user->id], $user);

        return response()->json(['message' => 'Kamu keluar dari buku ini.']);
    }

    public function transfer(Request $request, Notebook $notebook): NotebookResource
    {
        Gate::authorize('manage', $notebook);
        $data = $request->validate(['user_id' => ['required', 'integer']]);
        $me = $request->user();
        abort_if($data['user_id'] === $me->id, 422, 'Kamu sudah pemiliknya.');
        $target = $notebook->members()->where('user_id', $data['user_id'])->firstOrFail();

        DB::transaction(function () use ($notebook, $target, $me) {
            $notebook->members()->where('user_id', $me->id)->update(['role' => Role::Editor->value]);
            $target->update(['role' => Role::Owner->value]);
            $notebook->forceFill(['owner_id' => $target->user_id])->save();
        });
        $notebook->forgetRoles();

        Activity::log($notebook, $me, 'notebook.transferred', ['to' => $target->user_id]);
        Realtime::notebook($notebook, 'member.updated', ['user_id' => $target->user_id, 'role' => 'owner'], $me);
        Realtime::user($target->user_id, 'notebook.ownership', ['notebook_id' => $notebook->id]);

        return new NotebookResource($notebook->fresh()->load('owner')->loadCount(['members', 'pages']));
    }

    /** Remembers how far a member has read, for "new changes" badges. */
    public function seen(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $seq = min($request->validate(['seq' => ['required', 'integer', 'min:0']])['seq'], $notebook->head_seq);
        $notebook->members()->where('user_id', $request->user()->id)
            ->where('last_seen_seq', '<', $seq)
            ->update(['last_seen_seq' => $seq, 'last_active_at' => now()]);

        return response()->json(['last_seen_seq' => $seq]);
    }

    public function members(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);

        return MemberResource::collection($notebook->members()->with('user')->orderBy('created_at')->get());
    }

    public function updateMember(Request $request, Notebook $notebook, User $user): MemberResource
    {
        Gate::authorize('manage', $notebook);
        $data = $request->validate(['role' => ['required', Rule::in(Role::assignable())]]);
        abort_if($user->id === $notebook->owner_id, 422, 'Peran pemilik tidak bisa diubah. Gunakan serah kepemilikan.');

        $member = $notebook->members()->where('user_id', $user->id)->firstOrFail();
        $member->update(['role' => $data['role']]);
        $notebook->forgetRoles();

        Activity::log($notebook, $request->user(), 'member.role_changed', ['user_id' => $user->id, 'role' => $data['role']]);
        Realtime::notebook($notebook, 'member.updated', ['user_id' => $user->id, 'role' => $data['role']], $request->user());
        Realtime::user($user->id, 'notebook.role', ['notebook_id' => $notebook->id, 'role' => $data['role']]);

        return new MemberResource($member->load('user'));
    }

    public function removeMember(Request $request, Notebook $notebook, User $user): JsonResponse
    {
        Gate::authorize('manage', $notebook);
        abort_if($user->id === $notebook->owner_id, 422, 'Pemilik tidak bisa dikeluarkan.');
        $deleted = $notebook->members()->where('user_id', $user->id)->delete();
        abort_if($deleted === 0, 404);
        $notebook->forgetRoles();

        Activity::log($notebook, $request->user(), 'member.removed', ['user_id' => $user->id]);
        Realtime::notebook($notebook, 'member.removed', ['user_id' => $user->id], $request->user());
        Realtime::user($user->id, 'notebook.removed', ['notebook_id' => $notebook->id]);

        return response()->json(['message' => 'Anggota dikeluarkan.']);
    }
}
