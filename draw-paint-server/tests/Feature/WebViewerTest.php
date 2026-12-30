<?php

namespace Tests\Feature;

use Tests\TestCase;

class WebViewerTest extends TestCase
{
    public function test_viewer_page_loads_with_api_address_and_script(): void
    {
        $this->get('/app')->assertOk()
            ->assertSee(json_encode(url('/api/v1')), false)
            ->assertSeeInOrder(['page-art.js', 'editor.js', 'viewer.js'], false);
    }

    public function test_invite_page_offers_the_browser_viewer(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $url = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/invites", ['role' => 'viewer'])
            ->assertCreated()->json('data.url');
        $token = basename(parse_url($url, PHP_URL_PATH));

        $this->get("/i/{$token}")->assertOk()->assertSee(route('viewer')."#/invite/{$token}", false);
    }
}
