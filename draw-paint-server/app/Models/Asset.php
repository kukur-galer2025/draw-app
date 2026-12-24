<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class Asset extends Model
{
    use HasUlids;

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return ['meta' => 'array', 'size' => 'integer'];
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }

    public static function pathFor(string $notebookId, string $sha256): string
    {
        return 'notebooks/'.$notebookId.'/'.substr($sha256, 0, 2).'/'.$sha256;
    }
}
