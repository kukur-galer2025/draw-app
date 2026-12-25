<?php

namespace App\Collab;

/**
 * Turns PowerPoint and Word files into PDF. LibreOffice does the work in a sandboxed service without network or access
 * to this site's files (deploy/cloudpanel/konversi), because documents come from strangers. We only talk to its socket:
 * send the extension on one line and then the file, read back "OK" on one line and then the PDF.
 */
class OfficeConverter
{
    private const CHUNK = 256 * 1024;

    public static function enabled(): bool
    {
        return (string) config('collab.convert.address') !== '';
    }

    /** @throws ConversionFailed when this document cannot be converted; \RuntimeException when the service is unavailable */
    public function convert(string $source, string $extension, string $target): void
    {
        $socket = @stream_socket_client((string) config('collab.convert.address'), $code, $message, 10);
        if ($socket === false) {
            throw new \RuntimeException("Layanan konversi tidak bisa dihubungi: {$message}");
        }
        stream_set_timeout($socket, (int) config('collab.convert.timeout'));
        $in = fopen($source, 'rb');
        $part = $target.'.part';
        $out = fopen($part, 'wb');

        try {
            $sent = fwrite($socket, $extension."\n") !== false;
            while ($sent && ! feof($in)) {
                $sent = $this->writeAll($socket, (string) fread($in, self::CHUNK));
            }
            stream_socket_shutdown($socket, STREAM_SHUT_WR);

            $status = trim((string) fgets($socket, 64));
            if ($status === '') {
                // Killed by the memory or time limit, or busy with another document.
                throw new \RuntimeException('Layanan konversi berhenti sebelum selesai.');
            }
            if ($status !== 'OK') {
                throw new ConversionFailed('Dokumen ini tidak bisa diubah ke PDF. Coba simpan ulang di PowerPoint atau Word, atau ekspor sebagai PDF.');
            }
            stream_copy_to_stream($socket, $out);
            fclose($out);
            $out = null;
            if (! $this->isWholePdf($part)) {
                throw new \RuntimeException('Hasil konversi terpotong.');
            }
            rename($part, $target);
        } finally {
            fclose($socket);
            fclose($in);
            if ($out) {
                fclose($out);
            }
            if (is_file($part)) {
                unlink($part);
            }
        }
    }

    /** @param  resource  $socket */
    private function writeAll($socket, string $data): bool
    {
        while ($data !== '') {
            $n = @fwrite($socket, $data);
            if (! $n) {
                return false;
            }
            $data = substr($data, $n);
        }

        return true;
    }

    private function isWholePdf(string $path): bool
    {
        $size = filesize($path);
        if ($size < 100) {
            return false;
        }
        $f = fopen($path, 'rb');
        $head = fread($f, 5);
        fseek($f, -min(1024, $size), SEEK_END);
        $tail = stream_get_contents($f);
        fclose($f);

        return $head === '%PDF-' && str_contains($tail, '%%EOF');
    }
}
