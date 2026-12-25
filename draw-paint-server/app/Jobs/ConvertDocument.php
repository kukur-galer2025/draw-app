<?php

namespace App\Jobs;

use App\Collab\ConversionFailed;
use App\Collab\OfficeConverter;
use App\Models\Conversion;
use Illuminate\Contracts\Queue\ShouldQueue;
use Illuminate\Foundation\Queue\Queueable;

class ConvertDocument implements ShouldQueue
{
    use Queueable;

    public int $tries = 2;

    public int $backoff = 5;

    public int $timeout;

    public bool $deleteWhenMissingModels = true;

    public function __construct(public Conversion $conversion)
    {
        $this->timeout = (int) config('collab.convert.timeout') + 20;
    }

    public function handle(OfficeConverter $converter): void
    {
        $c = $this->conversion;
        if (! in_array($c->status, ['queued', 'running'], true)) {
            return;
        }
        $c->update(['status' => 'running']);
        $disk = Conversion::disk();
        try {
            $converter->convert($disk->path($c->sourcePath()), $c->extension, $disk->path($c->pdfPath()));
        } catch (\Throwable $e) {
            if ($this->cancelled()) {
                return;
            }
            if (! $e instanceof ConversionFailed) {
                throw $e;
            }
            $c->fail($e->getMessage());

            return;
        }
        if ($this->cancelled()) {
            return;
        }
        $disk->delete($c->sourcePath());
        $c->update(['status' => 'done']);
    }

    /** The user cancelled while LibreOffice was busy: the files are gone and nobody waits for the PDF. */
    private function cancelled(): bool
    {
        if (Conversion::whereKey($this->conversion->id)->exists()) {
            return false;
        }
        Conversion::disk()->deleteDirectory($this->conversion->folder());

        return true;
    }

    public function failed(?\Throwable $e): void
    {
        $this->conversion->fail('Dokumen ini terlalu berat atau server sedang sibuk. Coba lagi nanti, atau ekspor sebagai PDF dari PowerPoint atau Word.');
    }
}
