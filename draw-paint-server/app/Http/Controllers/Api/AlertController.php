<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Http\Resources\AlertResource;
use App\Models\Alert;
use App\Models\Comment;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;

/** The user's inbox: mentions, replies and new questions. Apps poll it; the web viewer also hears it live. */
class AlertController extends Controller
{
    public function index(Request $request): AnonymousResourceCollection
    {
        $request->validate([
            'after' => ['sometimes', 'string', 'size:26'],
            'unread' => ['sometimes', 'boolean'],
        ]);
        $user = $request->user();
        $alerts = Alert::visibleTo($user)
            ->when($request->filled('after'), fn ($q) => $q->where('id', '>', strtolower($request->input('after'))))
            ->when($request->boolean('unread'), fn ($q) => $q->whereNull('read_at'))
            ->with(['notebook:id,title', 'comment.user'])
            ->orderByDesc('id')->limit(50)->get();

        return AlertResource::collection($alerts)->additional(['unread' => $this->unread($request)]);
    }

    /** Mark as read: some alerts, everything in one thread, or all of them. */
    public function read(Request $request): JsonResponse
    {
        $data = $request->validate([
            'ids' => ['required_without_all:thread_id,all', 'array', 'max:100'],
            'ids.*' => ['string', 'size:26'],
            'thread_id' => ['sometimes', 'string', 'size:26'],
            'all' => ['sometimes', 'accepted'],
        ]);
        Alert::where('user_id', $request->user()->id)->whereNull('read_at')
            ->when(isset($data['ids']), fn ($q) => $q->whereIn('id', $data['ids']))
            ->when(isset($data['thread_id']), fn ($q) => $q->whereIn('comment_id', Comment::select('id')
                ->whereKey($data['thread_id'])->orWhere('parent_id', $data['thread_id'])))
            ->update(['read_at' => now()]);

        return response()->json(['unread' => $this->unread($request)]);
    }

    private function unread(Request $request): int
    {
        return Alert::visibleTo($request->user())->whereNull('read_at')->count();
    }
}
