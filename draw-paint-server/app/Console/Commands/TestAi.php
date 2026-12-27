<?php

namespace App\Console\Commands;

use App\Collab\AiFailed;
use App\Collab\NoteAi;
use Illuminate\Console\Command;

/** Asks every AI service with a key for one small summary, so a wrong key is noticed before the app offers the feature. */
class TestAi extends Command
{
    protected $signature = 'collab:tes-ai {layanan? : gemini, groq or openrouter; empty = every service with a key}';

    protected $description = 'Ask the AI services for one small summary each with the current keys';

    public function handle(NoteAi $ai): int
    {
        $all = config('collab.ai.services');
        $only = $this->argument('layanan');
        $services = array_filter($all, fn (array $service, string $id) => ($only === null || $id === $only) && $service['key'] !== '', ARRAY_FILTER_USE_BOTH);
        if ($services === []) {
            $this->error('Kuncinya masih kosong.');

            return self::FAILURE;
        }

        $refused = false;
        foreach ($services as $id => $service) {
            config(['collab.ai.services' => [$id => $service]]);
            try {
                $answer = $ai->summary([['text' => 'Catatan uji: air mendidih pada 100 °C di permukaan laut dan membeku pada 0 °C.', 'image' => null, 'mime' => null]], 'id');
                $this->info($service['name'].' menjawab: '.$answer['overview']);
            } catch (AiFailed $e) {
                if ($e->reason === 'off') {
                    $refused = true;
                    $this->error($service['name'].' menolak kuncinya.');
                } else {
                    // Free models are often full for a moment; the key itself was accepted.
                    $this->warn($service['name'].': '.$e->getMessage());
                }
            }
        }
        config(['collab.ai.services' => $all]);

        return $refused ? self::FAILURE : self::SUCCESS;
    }
}
