<?php

// Usage: php concurrency.php setup | worker <notebook> <user> <batches> <tag> | check <notebook>
require __DIR__.'/../../vendor/autoload.php';
$app = require __DIR__.'/../../bootstrap/app.php';
$app->make(Kernel::class)->bootstrap();
config(['broadcasting.default' => 'null']);

use App\Collab\OpLog;
use App\Enums\Role;
use App\Models\Notebook;
use App\Models\Op;
use App\Models\User;
use Illuminate\Contracts\Console\Kernel;
use Illuminate\Support\Facades\Artisan;

$cmd = $argv[1];
if ($cmd === 'setup') {
    Artisan::call('migrate:fresh', ['--force' => true]);
    $owner = User::factory()->create();
    $nb = Notebook::create(['owner_id' => $owner->id, 'title' => 'Uji paralel']);
    $nb->addMember($owner, Role::Owner);
    $page = $nb->pages()->create(['position' => 0]);
    $ids = [$owner->id];
    for ($i = 0; $i < 7; $i++) {
        $u = User::factory()->create();
        $nb->addMember($u, Role::Editor);
        $ids[] = $u->id;
    }
    echo json_encode(['notebook' => $nb->id, 'page' => $page->id, 'users' => $ids]);
} elseif ($cmd === 'worker') {
    [, , $nbId, $userId, $batches, $tag, $pageId] = $argv;
    $nb = Notebook::findOrFail($nbId);
    $user = User::findOrFail($userId);
    $log = app(OpLog::class);
    for ($b = 0; $b < (int) $batches; $b++) {
        $ops = [];
        for ($k = 0; $k < 5; $k++) {
            $ops[] = ['client_op_id' => "$tag-$b-$k", 'type' => 'stroke.add', 'page_id' => $pageId, 'payload' => ['p' => [[$b, $k, 0.5]]]];
        }
        $log->append($nb, $user, $ops);
        // Retry the same batch: must not create anything new.
        if ($b % 10 === 0) {
            $log->append($nb, $user, $ops);
        }
    }
    echo "done $tag\n";
} elseif ($cmd === 'check') {
    $seqs = Op::where('notebook_id', $argv[2])->orderBy('seq')->pluck('seq')->all();
    $n = count($seqs);
    $head = Notebook::find($argv[2])->head_seq;
    $ok = $seqs === range(1, $n) && $head === $n;
    echo json_encode(['ops' => $n, 'head_seq' => $head, 'contiguous_unique' => $ok, 'distinct_client_ids' => Op::where('notebook_id', $argv[2])->distinct()->count('client_op_id')]), "\n";
    exit($ok ? 0 : 1);
}
