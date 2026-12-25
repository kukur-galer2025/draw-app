<?php

namespace App\Models;

use Illuminate\Contracts\Filesystem\Filesystem;
use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Support\Facades\Storage;

/** One Office document on its way to becoming a PDF: uploading -> queued -> running -> done | failed. */
class Conversion extends Model
{
    use HasUlids;

    public const EXTENSIONS = ['pptx', 'ppt', 'docx', 'doc', 'odp', 'odt'];

    /** Converting needs real files on this machine, so this never goes to a cloud disk. */
    public const DISK = 'local';

    protected $guarded = ['id'];

    protected static function booted(): void
    {
        // After the row, so a conversion that is still running can tell that it was cancelled.
        static::deleted(function (self $c): void {
            self::disk()->deleteDirectory($c->folder());
        });
    }

    protected function casts(): array
    {
        return ['size' => 'integer'];
    }

    public static function disk(): Filesystem
    {
        return Storage::disk(self::DISK);
    }

    public function folder(): string
    {
        return 'conversions/'.$this->getKey();
    }

    public function sourcePath(): string
    {
        return $this->folder().'/masuk.'.$this->extension;
    }

    public function pdfPath(): string
    {
        return $this->folder().'/hasil.pdf';
    }

    public function received(): int
    {
        return self::disk()->exists($this->sourcePath()) ? self::disk()->size($this->sourcePath()) : 0;
    }

    public function fail(string $message): void
    {
        self::disk()->delete($this->sourcePath());
        $this->update(['status' => 'failed', 'error' => $message]);
    }
}
