<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Models\Asset;
use App\Models\Upload;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Event;
use Illuminate\Support\Facades\Storage;
use Tests\TestCase;

class AssetTest extends TestCase
{
    private function png(int $w = 40, int $h = 30): UploadedFile
    {
        return UploadedFile::fake()->image('foto.png', $w, $h);
    }

    public function test_upload_image_dedupes_and_downloads(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $file = $this->png();
        $bytes = file_get_contents($file->getRealPath());

        $res = $this->as($owner)->post("/api/v1/notebooks/{$nb->id}/assets", ['file' => $file, 'kind' => 'image', 'meta' => ['w' => 40, 'h' => 30]], ['Accept' => 'application/json'])
            ->assertCreated()->assertJsonPath('data.kind', 'image')->assertJsonPath('data.mime', 'image/png')->assertJsonPath('data.meta.w', 40);
        $id = $res->json('data.id');
        $this->assertSame(hash('sha256', $bytes), $res->json('data.sha256'));
        Storage::disk('local')->assertExists(Asset::find($id)->path);
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'asset.added');

        // Same bytes again: same asset, nothing new stored.
        $again = UploadedFile::fake()->createWithContent('lagi.png', $bytes);
        $this->post("/api/v1/notebooks/{$nb->id}/assets", ['file' => $again, 'kind' => 'image'], ['Accept' => 'application/json'])
            ->assertOk()->assertJsonPath('data.id', $id);
        $this->assertSame(1, Asset::count());

        $dl = $this->get("/api/v1/notebooks/{$nb->id}/assets/{$id}/download")->assertOk();
        $this->assertSame($bytes, $dl->streamedContent());
        $this->assertSame('"'.hash('sha256', $bytes).'"', $dl->headers->get('ETag'));
        $this->get("/api/v1/notebooks/{$nb->id}/assets/{$id}/download", ['If-None-Match' => '"'.hash('sha256', $bytes).'"'])->assertStatus(304);
    }

    public function test_download_supports_range_for_audio_seeking(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $file = $this->png(200, 200);
        $bytes = file_get_contents($file->getRealPath());
        $id = $this->as($owner)->post("/api/v1/notebooks/{$nb->id}/assets", ['file' => $file, 'kind' => 'image'], ['Accept' => 'application/json'])->json('data.id');

        $part = $this->get("/api/v1/notebooks/{$nb->id}/assets/{$id}/download", ['Range' => 'bytes=10-29']);
        $part->assertStatus(206);
        $this->assertSame(substr($bytes, 10, 20), $part->streamedContent());
    }

    public function test_type_checks_and_permissions(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $stranger = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $url = "/api/v1/notebooks/{$nb->id}/assets";

        $this->as($owner)->post($url, ['file' => UploadedFile::fake()->createWithContent('x.png', '<?php echo 1;'), 'kind' => 'image'], ['Accept' => 'application/json'])
            ->assertUnprocessable()->assertJsonValidationErrors('file');
        $this->post($url, ['file' => $this->png(), 'kind' => 'virus'], ['Accept' => 'application/json'])->assertUnprocessable();
        $this->post($url, ['file' => $this->png(), 'kind' => 'image', 'sha256' => str_repeat('0', 64)], ['Accept' => 'application/json'])->assertUnprocessable();

        $id = $this->post($url, ['file' => $this->png(), 'kind' => 'image'], ['Accept' => 'application/json'])->assertCreated()->json('data.id');

        $this->as($viewer)->post($url, ['file' => $this->png(), 'kind' => 'image'], ['Accept' => 'application/json'])->assertForbidden();
        $this->get("$url/{$id}/download")->assertOk();
        $this->getJson("$url?kind=image")->assertOk()->assertJsonCount(1, 'data');
        $this->as($stranger)->get("$url/{$id}/download", ['Accept' => 'application/json'])->assertNotFound();

        $other = $this->notebookOf($owner);
        $this->as($owner)->getJson("/api/v1/notebooks/{$other->id}/assets/{$id}")->assertNotFound();
    }

    public function test_delete_asset_rules(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);
        $url = "/api/v1/notebooks/{$nb->id}/assets";

        $mine = $this->as($owner)->post($url, ['file' => $this->png(10, 10), 'kind' => 'image'], ['Accept' => 'application/json'])->json('data.id');
        $theirs = $this->as($editor)->post($url, ['file' => $this->png(11, 11), 'kind' => 'image'], ['Accept' => 'application/json'])->json('data.id');

        $this->deleteJson("$url/{$mine}")->assertForbidden();
        $this->deleteJson("$url/{$theirs}")->assertOk();
        $path = Asset::find($mine)->path;
        $this->as($owner)->deleteJson("$url/{$mine}")->assertOk();
        Storage::disk('local')->assertMissing($path);
    }

    public function test_chunked_upload_with_resume_and_out_of_order_chunks(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $bytes = random_bytes(700 * 1024);
        $base = "/api/v1/notebooks/{$nb->id}/uploads";

        $init = $this->as($owner)->postJson($base, [
            'kind' => 'audio', 'mime' => 'audio/aac', 'filename' => 'kuliah.aac',
            'size' => strlen($bytes), 'sha256' => hash('sha256', $bytes), 'chunk_size' => 256 * 1024,
            'meta' => ['duration_ms' => 3_600_000],
        ])->assertCreated()->assertJsonPath('chunk_count', 3)->assertJsonPath('received', []);
        $id = $init->json('id');
        $chunks = str_split($bytes, 256 * 1024);

        $this->call('PUT', "$base/{$id}/chunks/2", [], [], [], ['HTTP_ACCEPT' => 'application/json'], $chunks[2])->assertOk();
        $this->call('PUT', "$base/{$id}/chunks/0", [], [], [], ['HTTP_ACCEPT' => 'application/json', 'HTTP_X_CHUNK_SHA256' => hash('sha256', $chunks[0])], $chunks[0])->assertOk();
        $this->call('PUT', "$base/{$id}/chunks/1", [], [], [], ['HTTP_ACCEPT' => 'application/json', 'HTTP_X_CHUNK_SHA256' => str_repeat('a', 64)], $chunks[1])->assertUnprocessable();
        $this->call('PUT', "$base/{$id}/chunks/1", [], [], [], ['HTTP_ACCEPT' => 'application/json'], 'terlalu-pendek')->assertUnprocessable();
        $this->call('PUT', "$base/{$id}/chunks/9", [], [], [], ['HTTP_ACCEPT' => 'application/json'], 'x')->assertUnprocessable();

        // Resume: the app asks which chunks the server already has.
        $this->getJson("$base/{$id}")->assertOk()->assertJsonPath('received', [0, 2]);
        $this->postJson("$base/{$id}/complete")->assertUnprocessable();

        $this->call('PUT', "$base/{$id}/chunks/1", [], [], [], ['HTTP_ACCEPT' => 'application/json'], $chunks[1])->assertOk();
        $done = $this->postJson("$base/{$id}/complete")->assertCreated()
            ->assertJsonPath('complete', true)->assertJsonPath('asset.kind', 'audio')->assertJsonPath('asset.size', strlen($bytes))
            ->assertJsonPath('asset.meta.duration_ms', 3_600_000);
        $asset = Asset::find($done->json('asset.id'));
        $this->assertSame($bytes, Storage::disk('local')->get($asset->path));
        $this->assertSame([], Storage::disk('local')->files("uploads/{$id}"));

        // Completing twice returns the same asset.
        $this->postJson("$base/{$id}/complete")->assertOk()->assertJsonPath('asset.id', $asset->id);

        // A new upload of the same bytes finishes instantly.
        $this->postJson($base, ['kind' => 'audio', 'mime' => 'audio/aac', 'size' => strlen($bytes), 'sha256' => hash('sha256', $bytes)])
            ->assertOk()->assertJsonPath('complete', true)->assertJsonPath('asset.id', $asset->id);
    }

    public function test_chunked_upload_detects_corruption_and_is_private_to_uploader(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);
        $bytes = random_bytes(300 * 1024);
        $base = "/api/v1/notebooks/{$nb->id}/uploads";

        $id = $this->as($owner)->postJson($base, [
            'kind' => 'audio', 'mime' => 'audio/aac', 'size' => strlen($bytes), 'sha256' => hash('sha256', 'bukan file ini'),
        ])->assertCreated()->json('id');
        $this->assertSame(1, Upload::find($id)->chunk_count);

        $this->as($editor)->getJson("$base/{$id}")->assertNotFound();

        $this->as($owner)->call('PUT', "$base/{$id}/chunks/0", [], [], [], ['HTTP_ACCEPT' => 'application/json'], $bytes)->assertOk();
        $this->postJson("$base/{$id}/complete")->assertUnprocessable();
        $this->assertNull(Upload::find($id));
        $this->assertSame(0, Asset::count());
    }

    public function test_chunked_upload_limits_and_cancel(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $base = "/api/v1/notebooks/{$nb->id}/uploads";

        $this->as($owner)->postJson($base, ['kind' => 'audio', 'mime' => 'audio/aac', 'size' => 600 * 1024 * 1024, 'sha256' => str_repeat('a', 64)])
            ->assertUnprocessable()->assertJsonValidationErrors('size');
        $this->postJson($base, ['kind' => 'image', 'mime' => 'application/x-msdownload', 'size' => 10, 'sha256' => str_repeat('a', 64)])
            ->assertUnprocessable()->assertJsonValidationErrors('mime');

        $id = $this->postJson($base, ['kind' => 'audio', 'mime' => 'audio/aac', 'size' => 10, 'sha256' => str_repeat('a', 64)])->json('id');
        $this->call('PUT', "$base/{$id}/chunks/0", [], [], [], ['HTTP_ACCEPT' => 'application/json'], '0123456789')->assertOk();
        $this->deleteJson("$base/{$id}")->assertOk();
        $this->assertNull(Upload::find($id));
        $this->assertSame([], Storage::disk('local')->allFiles("uploads/{$id}"));
    }
}
