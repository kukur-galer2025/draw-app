<?php

namespace Tests\Feature;

use Tests\TestCase;

class MetaTest extends TestCase
{
    public function test_public_config_describes_realtime_and_limits(): void
    {
        $this->getJson('/api/v1/config')->assertOk()
            ->assertJsonPath('api_version', 1)
            ->assertJsonPath('public_url', 'https://draw.amania.id')
            ->assertJsonPath('realtime.key', config('broadcasting.connections.reverb.key'))
            ->assertJsonPath('realtime.channel_prefix', 'presence-notebook.')
            ->assertJsonStructure(['limits' => ['ops_max_batch', 'upload_max_mb'], 'op_types']);
    }

    public function test_ai_is_offered_only_with_a_key_and_the_key_stays_here(): void
    {
        $this->aiKeys();
        $this->getJson('/api/v1/config')->assertOk()->assertJsonPath('ai', null);

        $this->aiKeys(groq: 'kunci-rahasia');
        $this->assertStringNotContainsString('kunci-rahasia', $this->getJson('/api/v1/config')->assertOk()
            ->assertJsonPath('ai.max_pages', 10)->assertJsonPath('ai.services', ['Groq'])->getContent());
    }

    public function test_health_reports_database_and_cache(): void
    {
        $this->getJson('/api/v1/health')->assertOk()
            ->assertJsonPath('status', 'ok')
            ->assertJsonPath('checks.database', 'ok')
            ->assertJsonPath('checks.cache', 'ok');
    }

    public function test_home_page(): void
    {
        $this->get('/')->assertOk()->assertSee('Prima-Notes');
    }
}
