<?php

namespace App\Policies;

use App\Enums\Role;
use App\Models\Notebook;
use App\Models\User;
use Illuminate\Auth\Access\Response;

class NotebookPolicy
{
    /** Members can read. Everyone else gets 404 so ids do not leak. */
    public function view(User $user, Notebook $notebook): Response
    {
        return $notebook->roleOf($user)
            ? Response::allow()
            : Response::denyAsNotFound();
    }

    public function edit(User $user, Notebook $notebook): Response
    {
        $role = $notebook->roleOf($user);
        if (! $role) {
            return Response::denyAsNotFound();
        }

        return $role->canEdit()
            ? Response::allow()
            : Response::deny('Peran Anda hanya bisa melihat buku ini.');
    }

    public function manage(User $user, Notebook $notebook): Response
    {
        $role = $notebook->roleOf($user);
        if (! $role) {
            return Response::denyAsNotFound();
        }

        return $role === Role::Owner
            ? Response::allow()
            : Response::deny('Hanya pemilik buku yang bisa melakukan ini.');
    }
}
