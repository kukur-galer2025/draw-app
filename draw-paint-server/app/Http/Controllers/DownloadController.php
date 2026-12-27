<?php

namespace App\Http\Controllers;

use App\Collab\AppRelease;
use Illuminate\Contracts\View\View;
use Symfony\Component\HttpFoundation\BinaryFileResponse;

/** Public download page for the Android app (it is not on Google Play yet). */
class DownloadController extends Controller
{
    public function page(): View
    {
        return view('download', ['release' => AppRelease::current()]);
    }

    public function apk(): BinaryFileResponse
    {
        $release = AppRelease::current();
        abort_if($release === null, 404);

        return response()->download(AppRelease::path(), "Prima-Notes-{$release['version_name']}.apk", [
            'Content-Type' => 'application/vnd.android.package-archive',
        ]);
    }
}
