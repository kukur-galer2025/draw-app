<?php

namespace Tests\Feature;

use Illuminate\Support\Facades\Storage;
use Tests\TestCase;

class AppReleaseTest extends TestCase
{
    protected function setUp(): void
    {
        parent::setUp();
        Storage::fake('release');
    }

    private function publish(int $size): void
    {
        Storage::disk('release')->put('draw-paint.apk', 'isi-apk');
        Storage::disk('release')->put('release.json', json_encode([
            'version_code' => 8, 'version_name' => '0.9.0', 'size' => $size, 'notes' => ['Catatan cepat', 5],
        ]));
    }

    public function test_published_release_is_offered_and_downloadable(): void
    {
        $this->publish(7);
        $this->getJson('/api/v1/config')->assertJsonPath('app.version_code', 8)
            ->assertJsonPath('app.notes', ['Catatan cepat'])->assertJsonPath('app.url', route('download'));
        $this->get('/unduh')->assertOk()->assertSee('0.9.0')->assertSee(route('download.apk'), false);
        $this->get('/unduh/draw-paint.apk')->assertOk()
            ->assertHeader('Content-Type', 'application/vnd.android.package-archive')
            ->assertDownload('Prima-Notes-0.9.0.apk');
    }

    public function test_notes_written_as_text_do_not_break_the_config(): void
    {
        Storage::disk('release')->put('draw-paint.apk', 'isi-apk');
        Storage::disk('release')->put('release.json', json_encode(['version_code' => 8, 'version_name' => '0.9.0', 'size' => 7, 'notes' => 'Perbaikan']));
        $this->getJson('/api/v1/config')->assertOk()->assertJsonPath('app.notes', ['Perbaikan']);
    }

    public function test_missing_or_incomplete_release_is_not_offered(): void
    {
        $this->getJson('/api/v1/config')->assertJsonPath('app', null);
        $this->get('/unduh')->assertOk()->assertDontSee(route('download.apk'), false);
        $this->get('/unduh/draw-paint.apk')->assertNotFound();

        $this->publish(999); // half uploaded
        $this->getJson('/api/v1/config')->assertJsonPath('app', null);
    }
}
