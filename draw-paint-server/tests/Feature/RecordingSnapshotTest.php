<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Models\Asset;
use App\Models\Notebook;
use App\Models\Op;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Tests\TestCase;

class RecordingSnapshotTest extends TestCase
{
    private function asset(Notebook $nb, string $kind, string $content, string $name): string
    {
        return $this->post("/api/v1/notebooks/{$nb->id}/assets", [
            'file' => UploadedFile::fake()->createWithContent($name, $content), 'kind' => $kind,
        ], ['Accept' => 'application/json'])->assertSuccessful()->json('data.id');
    }

    private function pngBytes(int $seed): string
    {
        $img = imagecreatetruecolor(8, 8);
        imagefill($img, 0, 0, $seed);
        ob_start();
        imagepng($img);

        return ob_get_clean();
    }

    public function test_recording_lifecycle_with_marks(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $page = $this->firstPageId($nb);
        $base = "/api/v1/notebooks/{$nb->id}/recordings";

        $rec = $this->as($owner)->postJson($base, [
            'title' => 'Kuliah 1', 'client_ref' => 'rec-1', 'started_at' => '2026-12-23T08:00:00+07:00',
            'marks' => [['page_id' => $page, 't' => 1200, 'bounds' => [1, 2, 30, 40]]],
        ])->assertCreated()->assertJsonPath('data.marks_count', 1)->json('data.id');

        $this->postJson($base, ['title' => 'Kuliah 1', 'client_ref' => 'rec-1'])->assertOk()->assertJsonPath('data.id', $rec);

        $this->postJson("$base/{$rec}/marks", ['marks' => [['page_id' => $page, 't' => 5000], ['page_id' => $page, 't' => 9000, 'op_seq' => 3]], 'duration_ms' => 9500])
            ->assertOk()->assertJsonPath('marks_count', 3);
        $this->postJson("$base/{$rec}/marks", ['marks' => [['page_id' => $page]]])->assertUnprocessable();

        $wav = 'RIFF'.pack('V', 36).'WAVEfmt '.pack('VvvVVvv', 16, 1, 1, 8000, 8000, 1, 8).'data'.pack('V', 0);
        $audio = $this->asset($nb, 'audio', $wav, 'kuliah.wav');
        $image = $this->asset($nb, 'image', $this->pngBytes(0x00FF00), 'a.png');
        $this->patchJson("$base/{$rec}", ['asset_id' => $image])->assertUnprocessable();
        $this->patchJson("$base/{$rec}", ['asset_id' => $audio, 'title' => 'Kuliah 1 - Limit'])->assertOk()
            ->assertJsonPath('data.asset_id', $audio)->assertJsonPath('data.duration_ms', 9500);

        $show = $this->as($viewer)->getJson("$base/{$rec}")->assertOk();
        $this->assertSame([1200, 5000, 9000], array_column($show->json('data.marks'), 't'));
        $this->getJson($base)->assertOk()->assertJsonCount(1, 'data')->assertJsonMissingPath('data.0.marks');
        $this->postJson("$base/{$rec}/marks", ['marks' => [['page_id' => $page, 't' => 1]]])->assertForbidden();

        // The audio cannot be deleted while a recording uses it.
        $this->as($owner)->deleteJson("/api/v1/notebooks/{$nb->id}/assets/{$audio}")->assertUnprocessable();
        $this->deleteJson("$base/{$rec}")->assertOk();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/assets/{$audio}")->assertOk();
    }

    public function test_live_recording_appends_audio_segments_in_order(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $base = "/api/v1/notebooks/{$nb->id}/recordings";
        $first = $this->asset($nb, 'audio', "\xFF\xF1\x50\x80".random_bytes(2044), 'seg0.aac');
        $second = $this->asset($nb, 'audio', "\xFF\xF1\x50\x80".random_bytes(2044), 'seg1.aac');
        $image = $this->asset($nb, 'image', $this->pngBytes(4), 'i.png');

        $rec = $this->as($owner)->postJson($base, ['title' => 'Kuliah langsung', 'client_ref' => 'live-1'])->assertCreated()->json('data.id');
        $url = "$base/{$rec}/segments";

        $this->postJson($url, ['asset_id' => $second, 'index' => 1])->assertUnprocessable();
        $this->postJson($url, ['asset_id' => $image, 'index' => 0])->assertUnprocessable();
        $this->postJson($url, ['asset_id' => $first, 'index' => 0, 'duration_ms' => 60000])->assertOk()->assertJsonPath('segments', [$first]);
        // A retry of a piece that already arrived is harmless; different audio in that slot is not.
        $this->postJson($url, ['asset_id' => $first, 'index' => 0])->assertOk()->assertJsonPath('segments', [$first]);
        $this->postJson($url, ['asset_id' => $second, 'index' => 0])->assertStatus(409);
        $this->postJson($url, ['asset_id' => $second, 'index' => 1, 'duration_ms' => 120000])->assertOk()->assertJsonPath('segments', [$first, $second]);

        $this->as($viewer)->getJson("$base/{$rec}")->assertOk()
            ->assertJsonPath('data.segments', [$first, $second])->assertJsonPath('data.duration_ms', 120000);
        $this->postJson($url, ['asset_id' => $first, 'index' => 2])->assertForbidden();
        $this->as($owner)->deleteJson("/api/v1/notebooks/{$nb->id}/assets/{$second}")->assertUnprocessable();
    }

    public function test_snapshot_rules_and_history(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => array_map(fn () => $this->op(pageId: $page), range(1, 5))]);
        $snapA = $this->asset($nb, 'snapshot', $this->pngBytes(1), 's1.png');
        $snapB = $this->asset($nb, 'snapshot', $this->pngBytes(2), 's2.png');
        $image = $this->asset($nb, 'image', $this->pngBytes(3), 'i.png');
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/snapshots";

        $this->postJson($url, ['asset_id' => $image, 'seq' => 3])->assertUnprocessable();
        $this->postJson($url, ['asset_id' => $snapA, 'seq' => 99])->assertUnprocessable();
        $this->postJson($url, ['asset_id' => (string) Str::ulid(), 'seq' => 1])->assertUnprocessable();
        $this->postJson($url, ['asset_id' => $snapA, 'seq' => 4])->assertCreated();
        $this->postJson($url, ['asset_id' => $snapB, 'seq' => 2])->assertStatus(409);
        $this->postJson($url, ['asset_id' => $snapB, 'seq' => 5])->assertCreated();

        $this->assertSame([5, 4], array_column($this->getJson($url)->assertOk()->json('data'), 'seq'));
        $sync = $this->getJson("/api/v1/notebooks/{$nb->id}/sync")->assertOk();
        $this->assertSame(['asset_id' => $snapB, 'seq' => 5], $sync->json('pages.0.snapshot'));
        $this->assertSame(5, $sync->json('replay_from_seq'));
    }

    public function test_snapshot_based_on_an_outdated_base_is_rejected_with_the_current_one(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => array_map(fn () => $this->op(pageId: $page), range(1, 3))]);
        $base = $this->asset($nb, 'snapshot', $this->pngBytes(1), 'base.png');
        $theirs = $this->asset($nb, 'snapshot', $this->pngBytes(2), 'theirs.png');
        $mine = $this->asset($nb, 'snapshot', $this->pngBytes(3), 'mine.png');
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/snapshots";

        $this->postJson($url, ['asset_id' => $base, 'seq' => 1, 'base_asset_id' => null])->assertCreated();
        $this->postJson($url, ['asset_id' => $theirs, 'seq' => 2, 'base_asset_id' => $base])->assertCreated();

        $this->postJson($url, ['asset_id' => $mine, 'seq' => 3, 'base_asset_id' => $base])
            ->assertStatus(409)
            ->assertJsonPath('code', 'snapshot_conflict')
            ->assertJsonPath('snapshot', ['asset_id' => $theirs, 'seq' => 2]);

        // Retrying the snapshot that is already current is accepted.
        $this->postJson($url, ['asset_id' => $theirs, 'seq' => 2, 'base_asset_id' => $base])->assertCreated();
        // After merging, the client sends the current snapshot as its base.
        $this->postJson($url, ['asset_id' => $mine, 'seq' => 3, 'base_asset_id' => $theirs])->assertCreated();
        // Clients that do not send a base keep the old behaviour.
        $this->postJson($url, ['asset_id' => $base, 'seq' => 3])->assertCreated();
    }

    public function test_compaction_prunes_covered_ops_and_flags_snapshot_required(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$p1, $p2] = $nb->pages()->pluck('id')->all();
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [
            $this->op(pageId: $p1), $this->op(pageId: $p1), $this->op(pageId: $p2), $this->op(pageId: $p1),
        ]]);
        $snap = $this->asset($nb, 'snapshot', $this->pngBytes(9), 's.png');
        $this->postJson("/api/v1/notebooks/{$nb->id}/pages/{$p1}/snapshots", ['asset_id' => $snap, 'seq' => 2])->assertCreated();

        // Too recent: kept.
        Artisan::call('collab:compact');
        $this->assertSame(4, Op::count());

        $this->travel(8)->days();
        Artisan::call('collab:compact', ['--dry-run' => true]);
        $this->assertSame(4, Op::count());
        Artisan::call('collab:compact');
        $this->assertSame([3, 4], Op::orderBy('seq')->pluck('seq')->all());
        $this->assertSame(2, $nb->pages()->find($p1)->ops_floor);

        $res = $this->getJson("/api/v1/notebooks/{$nb->id}/ops?after=0")->assertOk();
        $this->assertSame([$p1], $res->json('snapshot_required'));
        $this->assertSame([3, 4], array_column($res->json('ops'), 'seq'));
        $this->assertSame([], $this->getJson("/api/v1/notebooks/{$nb->id}/ops?after=2")->json('snapshot_required'));
        $this->assertSame([], $this->getJson("/api/v1/notebooks/{$nb->id}/ops?after=0&page_id={$p2}")->json('snapshot_required'));
    }

    public function test_prune_purges_old_trash_stale_uploads_and_dead_invites(): void
    {
        $owner = $this->user();
        $old = $this->notebookOf($owner, ['title' => 'Lama', 'pages' => 2]);
        $fresh = $this->notebookOf($owner, ['title' => 'Baru']);
        $assetId = $this->asset($old, 'image', $this->pngBytes(5), 'x.png');
        $assetPath = Asset::find($assetId)->path;
        $this->postJson("/api/v1/notebooks/{$fresh->id}/uploads", ['kind' => 'audio', 'mime' => 'audio/aac', 'size' => 10, 'sha256' => str_repeat('b', 64)])->assertCreated();
        $inviteId = $this->postJson("/api/v1/notebooks/{$fresh->id}/invites", ['role' => 'viewer', 'expires_in_days' => 1])->json('data.id');
        $pageGone = $fresh->pages()->value('id');
        $this->postJson("/api/v1/notebooks/{$fresh->id}/pages")->assertCreated();
        $this->postJson("/api/v1/notebooks/{$fresh->id}/ops", ['ops' => [$this->op(pageId: $pageGone)]])->assertCreated();
        $this->deleteJson("/api/v1/notebooks/{$fresh->id}/pages/{$pageGone}")->assertOk();
        $this->deleteJson("/api/v1/notebooks/{$old->id}")->assertOk();

        $this->travel(40)->days();
        Artisan::call('collab:prune');

        $this->assertDatabaseMissing('notebooks', ['id' => $old->id]);
        Storage::disk('local')->assertMissing($assetPath);
        $this->assertDatabaseHas('notebooks', ['id' => $fresh->id]);
        $this->assertDatabaseCount('uploads', 0);
        $this->assertDatabaseMissing('invites', ['id' => $inviteId]);
        $this->assertDatabaseMissing('pages', ['id' => $pageGone]);
        $this->assertSame(0, Op::where('page_id', $pageGone)->count());
    }

    public function test_prune_thins_out_old_page_contents_but_never_the_current_one(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$page, $quiet] = $nb->pages()->pluck('id')->all();
        $save = function (int $seed, string $pageId) use ($nb): string {
            $id = $this->asset($nb, 'snapshot', $this->pngBytes($seed), "s{$seed}.png");
            $this->postJson("/api/v1/notebooks/{$nb->id}/pages/{$pageId}/snapshots", ['asset_id' => $id, 'seq' => 0])->assertCreated();

            return $id;
        };

        $this->travelTo(now()->startOfDay()->addHours(9));
        $untouched = $save(1, $quiet);
        $ancient = $save(2, $page);
        $this->travel(40)->days();
        $morning = $save(3, $page);
        $this->travel(2)->hours();
        $noon = $save(4, $page);
        $this->travel(5)->days();
        $rejected = $this->asset($nb, 'snapshot', $this->pngBytes(5), 'never-accepted.png');
        $this->travel(2)->days();
        $recent = $save(6, $page);
        $this->travel(1)->hours();
        $current = $save(7, $page);
        $uploading = $this->asset($nb, 'snapshot', $this->pngBytes(8), 'uploading.png');

        Artisan::call('collab:prune');

        $this->assertEqualsCanonicalizing([$noon, $recent, $current], $nb->pages()->find($page)->snapshots()->pluck('asset_id')->all());
        $this->assertSame([$untouched], $nb->pages()->find($quiet)->snapshots()->pluck('asset_id')->all());
        $this->assertEqualsCanonicalizing([$untouched, $noon, $recent, $current, $uploading], Asset::where('kind', 'snapshot')->pluck('id')->all());
        foreach (Asset::where('kind', 'snapshot')->get() as $asset) {
            Storage::disk('local')->assertExists($asset->path);
        }
        $this->assertCount(5, Storage::disk('local')->allFiles("notebooks/{$nb->id}"));
        $this->assertDatabaseMissing('assets', ['id' => $ancient]);
        $this->assertDatabaseMissing('assets', ['id' => $morning]);
        $this->assertDatabaseMissing('assets', ['id' => $rejected]);

        // The same file sent again counts as new, so it is not taken away before it is used.
        $this->travel(3)->days();
        $this->assertSame($uploading, $this->asset($nb, 'snapshot', $this->pngBytes(8), 'uploading.png'));
        Artisan::call('collab:prune');
        $this->assertDatabaseHas('assets', ['id' => $uploading]);
    }

    public function test_newest_transcript_wins_and_only_shows_on_the_recording_detail(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $base = "/api/v1/notebooks/{$nb->id}/recordings";
        $rec = $this->as($owner)->postJson($base, ['title' => 'Kuliah 3'])->assertCreated()->json('data.id');
        $segments = [['start_ms' => 0, 'end_ms' => 4200, 'text' => 'limit fungsi di tak hingga']];

        $this->putJson("$base/{$rec}/transcript", ['updated_at' => 2000, 'language' => 'id-ID', 'segments' => $segments])
            ->assertOk()->assertJsonPath('transcript_updated_at', 2000);
        $this->putJson("$base/{$rec}/transcript", ['updated_at' => 1000, 'language' => 'id-ID', 'segments' => []])
            ->assertOk()->assertJsonPath('transcript_updated_at', 2000);
        $this->putJson("$base/{$rec}/transcript", ['updated_at' => 3000, 'language' => 'id-ID', 'segments' => [['start_ms' => 0, 'end_ms' => 1]]])
            ->assertUnprocessable();

        $this->as($viewer)->getJson($base)->assertOk()
            ->assertJsonPath('data.0.transcript_updated_at', 2000)->assertJsonMissingPath('data.0.transcript');
        $this->getJson("$base/{$rec}")->assertOk()->assertJsonPath('data.transcript.segments.0.text', 'limit fungsi di tak hingga');
        $this->putJson("$base/{$rec}/transcript", ['updated_at' => 4000, 'language' => 'id-ID', 'segments' => []])->assertForbidden();
    }
}
