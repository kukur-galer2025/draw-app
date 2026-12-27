<?php

namespace Tests\Feature;

use Tests\TestCase;

class PrivacyPageTest extends TestCase
{
    public function test_privacy_page_is_public_and_explains_account_deletion(): void
    {
        config(['collab.privacy_contact' => '']);

        $this->get('/privasi')->assertOk()
            ->assertSee('Kebijakan Privasi')
            ->assertSee('id="hapus-akun"', false)
            ->assertSee('Mikrofon')
            ->assertSee('30 hari')
            ->assertSee('id="cerita"', false)
            ->assertSee('paling lama '.config('collab.stories.max_days').' hari')
            ->assertSee('Masuk dengan Google (opsional)')
            ->assertSee('Google Gemini')
            ->assertSee('OpenRouter')
            ->assertSee('18 tahun ke atas')
            ->assertDontSee('mailto:', false);
    }

    public function test_contact_is_shown_when_configured(): void
    {
        config(['collab.privacy_contact' => 'privasi@contoh.test']);

        $this->get('/privasi')->assertOk()->assertSee('mailto:privasi@contoh.test', false);
    }

    public function test_english_alias_redirects(): void
    {
        $this->get('/privacy')->assertRedirect('/privasi')->assertStatus(301);
    }

    public function test_every_layout_page_links_to_the_policy(): void
    {
        $this->get('/')->assertOk()->assertSee(route('privacy'), false);
    }
}
