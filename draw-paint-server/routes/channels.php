<?php

use App\Models\Notebook;
use App\Models\User;
use Illuminate\Support\Facades\Broadcast;

// Personal feed: added to / removed from notebooks, ownership changes.
Broadcast::channel('App.Models.User.{id}', function (User $user, $id) {
    return (int) $user->id === (int) $id;
});

// One presence channel per notebook: ops, changes, who is online, and
// client events (live cursors, in-progress strokes) between members.
Broadcast::channel('notebook.{notebookId}', function (User $user, string $notebookId) {
    $notebook = Notebook::find($notebookId);
    $role = $notebook?->roleOf($user);
    if (! $role) {
        return false;
    }
    $notebook->members()->where('user_id', $user->id)->update(['last_active_at' => now()]);

    return [
        'id' => $user->id,
        'name' => $user->name,
        'color' => $user->displayColor(),
        'role' => $role->value,
    ];
});
