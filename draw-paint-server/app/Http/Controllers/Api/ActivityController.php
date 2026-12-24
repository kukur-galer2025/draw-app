<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Http\Resources\ActivityResource;
use App\Models\Notebook;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

class ActivityController extends Controller
{
    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);

        return ActivityResource::collection(
            $notebook->events()->with('user')->orderByDesc('id')->cursorPaginate(50)
        );
    }
}
