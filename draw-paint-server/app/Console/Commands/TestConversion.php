<?php

namespace App\Console\Commands;

use App\Collab\OfficeConverter;
use Illuminate\Console\Command;

/** Runs a small Word file through the real conversion service. Used by the installer before the feature is switched on. */
class TestConversion extends Command
{
    protected $signature = 'collab:tes-konversi {address? : Service address, default from the configuration} {--file= : Convert this file instead} {--out= : Keep the PDF here}';

    protected $description = 'Convert a sample document with the LibreOffice service';

    public function handle(OfficeConverter $converter): int
    {
        if ($this->argument('address')) {
            config(['collab.convert.address' => $this->argument('address')]);
        }
        if (! OfficeConverter::enabled()) {
            $this->error('COLLAB_CONVERT_ADDRESS belum diisi.');

            return self::FAILURE;
        }
        $source = $this->option('file') ?: tempnam(sys_get_temp_dir(), 'dp');
        $target = $this->option('out') ?: tempnam(sys_get_temp_dir(), 'dp');
        $started = microtime(true);
        try {
            if (! $this->option('file')) {
                $this->writeSample($source);
            }
            $converter->convert($source, $this->option('file') ? strtolower(pathinfo($source, PATHINFO_EXTENSION)) : 'docx', $target);
            $this->info(sprintf('Konversi berhasil: PDF %d KB dalam %.1f detik.', filesize($target) / 1024, microtime(true) - $started));

            return self::SUCCESS;
        } catch (\Throwable $e) {
            $this->error('Konversi gagal: '.$e->getMessage());

            return self::FAILURE;
        } finally {
            if (! $this->option('file')) {
                @unlink($source);
            }
            if (! $this->option('out')) {
                @unlink($target);
            }
        }
    }

    private function writeSample(string $path): void
    {
        $zip = new \ZipArchive;
        $zip->open($path, \ZipArchive::CREATE | \ZipArchive::OVERWRITE);
        $zip->addFromString('[Content_Types].xml', '<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>');
        $zip->addFromString('_rels/.rels', '<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>');
        $zip->addFromString('word/document.xml', '<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Tes konversi Prima-Notes</w:t></w:r></w:p></w:body></w:document>');
        $zip->close();
    }
}
