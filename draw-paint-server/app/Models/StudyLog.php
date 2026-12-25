<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/** Flashcard reviews per day from one device of one user. */
class StudyLog extends Model
{
    protected $guarded = ['id'];

    protected function casts(): array
    {
        return ['days' => 'array'];
    }
}
