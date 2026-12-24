<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\OpsAppended;
use App\Models\Op;
use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Support\Facades\Event;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Str;
use Tests\TestCase;

class OpTest extends TestCase
{
    public function test_batch_gets_contiguous_seq_and_broadcasts_inline(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);

        $res = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [
            $this->op('stroke.add', $page), $this->op('text.add', $page, ['text' => 'Limit x→0']), $this->op('stroke.add', $page),
        ]], ['X-Socket-ID' => '1234.5678'])->assertCreated()->assertJsonPath('head_seq', 3);

        $this->assertSame([1, 2, 3], array_column($res->json('results'), 'seq'));
        Event::assertDispatched(OpsAppended::class, function (OpsAppended $e) use ($nb, $owner) {
            return $e->notebookId === $nb->id && $e->fromSeq === 1 && $e->toSeq === 3
                && $e->userId === $owner->id && count($e->ops) === 3 && $e->ops[1]['payload']['text'] === 'Limit x→0'
                && $e->socket === '1234.5678'
                && $e->broadcastOn()[0]->name === "presence-notebook.{$nb->id}"
                && $e->broadcastAs() === 'ops.appended';
        });
    }

    public function test_retry_is_idempotent(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $ops = [$this->op(pageId: $page, id: 'a'), $this->op(pageId: $page, id: 'b')];

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => $ops])->assertCreated();
        $retry = $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [...$ops, $this->op(pageId: $page, id: 'c')]])->assertCreated();

        $this->assertSame([
            ['client_op_id' => 'a', 'seq' => 1, 'duplicate' => true],
            ['client_op_id' => 'b', 'seq' => 2, 'duplicate' => true],
            ['client_op_id' => 'c', 'seq' => 3, 'duplicate' => false],
        ], $retry->json('results'));
        $this->assertSame(3, Op::count());

        // A full duplicate batch stores nothing and does not broadcast.
        Event::fake([OpsAppended::class]);
        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => $ops])->assertOk();
        Event::assertNotDispatched(OpsAppended::class);
    }

    public function test_same_client_op_id_from_two_users_is_two_ops(): void
    {
        $owner = $this->user();
        $friend = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $friend, Role::Editor);
        $page = $this->firstPageId($nb);

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page, id: 'x')]])->assertCreated();
        $this->as($friend)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page, id: 'x')]])
            ->assertCreated()->assertJsonPath('results.0.seq', 2);
    }

    public function test_duplicate_ids_inside_one_batch_are_stored_once(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $res = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page, id: 'z'), $this->op(pageId: $page, id: 'z')]]);
        $this->assertSame([1, 1], array_column($res->json('results'), 'seq'));
        $this->assertSame(1, Op::count());
    }

    public function test_fetch_after_cursor_with_paging_and_page_filter(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$p1, $p2] = $nb->pages()->pluck('id')->all();
        $ops = [];
        for ($i = 0; $i < 7; $i++) {
            $ops[] = $this->op(pageId: $i % 2 ? $p2 : $p1);
        }
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => $ops])->assertCreated();

        $first = $this->getJson("/api/v1/notebooks/{$nb->id}/ops?after=0&limit=3")->assertOk();
        $this->assertSame([1, 2, 3], array_column($first->json('ops'), 'seq'));
        $this->assertTrue($first->json('has_more'));
        $this->assertSame(3, $first->json('next_after'));
        $this->assertSame(7, $first->json('head_seq'));

        $rest = $this->getJson("/api/v1/notebooks/{$nb->id}/ops?after=3&limit=10")->assertOk();
        $this->assertSame([4, 5, 6, 7], array_column($rest->json('ops'), 'seq'));
        $this->assertFalse($rest->json('has_more'));

        $onlyP2 = $this->getJson("/api/v1/notebooks/{$nb->id}/ops?page_id={$p2}")->assertOk();
        $this->assertSame([2, 4, 6], array_column($onlyP2->json('ops'), 'seq'));
        $this->assertSame($owner->id, $onlyP2->json('ops.0.user_id'));
        $this->assertIsInt($onlyP2->json('ops.0.at'));
    }

    public function test_large_batch_is_announced_without_inline_ops(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $points = array_map(fn ($i) => [$i, $i * 2, 0.5], range(1, 800));

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op('stroke.add', $page, ['points' => $points])]])->assertCreated();
        Event::assertDispatched(OpsAppended::class, fn (OpsAppended $e) => $e->ops === null && $e->broadcastWith()['inline'] === false && $e->toSeq === 1);
    }

    public function test_validation_rules(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $url = "/api/v1/notebooks/{$nb->id}/ops";
        $this->as($owner);

        $this->postJson($url, ['ops' => []])->assertUnprocessable();
        $this->postJson($url, ['ops' => [$this->op('hack.everything', $page)]])->assertUnprocessable()->assertJsonValidationErrors('ops.0.type');
        $this->postJson($url, ['ops' => [['type' => 'stroke.add']]])->assertUnprocessable()->assertJsonValidationErrors('ops.0.client_op_id');

        config(['collab.ops.max_batch' => 3]);
        $this->postJson($url, ['ops' => array_map(fn () => $this->op(pageId: $page), range(1, 4))])->assertUnprocessable();

        config(['collab.ops.max_payload_bytes' => 200]);
        $this->postJson($url, ['ops' => [$this->op('stroke.add', $page, ['points' => array_fill(0, 50, [1, 2, 3])])]])
            ->assertUnprocessable()->assertJsonValidationErrors('ops.0.payload');

        $this->assertSame(0, Op::count());
    }

    public function test_ops_for_foreign_page_fail_and_for_deleted_page_are_rejected_individually(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$p1, $p2] = $nb->pages()->pluck('id')->all();
        $other = $this->notebookOf($owner);
        $this->as($owner);

        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $this->firstPageId($other))]])
            ->assertUnprocessable()->assertJsonValidationErrors('ops');
        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: (string) Str::ulid())]])->assertUnprocessable();

        $this->deleteJson("/api/v1/notebooks/{$nb->id}/pages/{$p2}")->assertOk();
        $res = $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $p2, id: 'gone'), $this->op(pageId: $p1, id: 'ok')]])
            ->assertCreated();
        $this->assertSame(['client_op_id' => 'gone', 'seq' => null, 'duplicate' => false, 'rejected' => 'page_deleted'], $res->json('results.0'));
        $this->assertSame(1, $res->json('results.1.seq'));
    }

    public function test_notebook_level_ops_without_page(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [['client_op_id' => 'u1', 'type' => 'undo']]])
            ->assertCreated()->assertJsonPath('results.0.seq', 1);
    }

    public function test_many_writers_never_share_or_skip_a_seq(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $writers = [$owner];
        foreach (range(1, 3) as $_) {
            $u = $this->user();
            $this->share($nb, $u, Role::Editor);
            $writers[] = $u;
        }

        for ($round = 0; $round < 10; $round++) {
            foreach ($writers as $w) {
                $this->as($w)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page), $this->op(pageId: $page)]])->assertCreated();
            }
        }

        $seqs = Op::where('notebook_id', $nb->id)->orderBy('seq')->pluck('seq')->all();
        $this->assertSame(range(1, 80), $seqs);
        $this->assertSame(80, $nb->fresh()->head_seq);
    }

    public function test_ops_rate_limit(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        RateLimiter::for('ops', fn ($r) => Limit::perMinute(3)->by('t'.$r->user()->id));

        $this->as($owner);
        for ($i = 0; $i < 3; $i++) {
            $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page)]])->assertCreated();
        }
        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page)]])->assertStatus(429);
    }
}
