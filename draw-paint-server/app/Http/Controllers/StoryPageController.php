<?php

namespace App\Http\Controllers;

use App\Models\Story;
use Illuminate\Http\Response;
use Symfony\Component\HttpFoundation\BinaryFileResponse;

/** The public side of a story: anyone with the link can open it, nobody can find it without. */
class StoryPageController extends Controller
{
    public function show(string $token): Response
    {
        $story = Story::findOpen($token)?->load('user');

        // The address is the key, so it must not travel to other sites or stay in shared caches.
        return ($story ? response()->view('story', ['story' => $story, 'token' => $token]) : response()->view('story-gone', status: 404))
            ->withHeaders(['Referrer-Policy' => 'no-referrer', 'Cache-Control' => 'private, no-store']);
    }

    public function file(string $token, string $file): BinaryFileResponse
    {
        $story = Story::findOpen($token);
        abort_if($story === null || ! isset($story->files[$file]), 404);

        return response()->file(Story::disk()->path($story->filePath($file)), [
            'Content-Type' => Story::mime($file),
            'Cache-Control' => 'private, max-age=3600',
            'X-Content-Type-Options' => 'nosniff',
            'X-Robots-Tag' => 'noindex',
        ]);
    }
}
