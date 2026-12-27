<?php

namespace App\Http\Controllers\Api;

use App\Collab\AppRelease;
use App\Collab\GoogleAccount;
use App\Collab\NoteAi;
use App\Collab\OfficeConverter;
use App\Http\Controllers\Controller;
use App\Models\Conversion;
use Illuminate\Http\JsonResponse;
use Illuminate\Support\Facades\Cache;
use Illuminate\Support\Facades\DB;

class MetaController extends Controller
{
    /** Public client configuration, so the app never hardcodes server details. */
    public function config(): JsonResponse
    {
        $reverb = config('broadcasting.connections.reverb');

        return response()->json([
            'api_version' => 1,
            'public_url' => config('collab.public_url'),
            'realtime' => [
                'driver' => 'pusher-protocol',
                'key' => $reverb['key'] ?? null,
                'host' => config('collab.realtime.host'),
                'port' => config('collab.realtime.port'),
                'scheme' => config('collab.realtime.scheme'),
                'auth_endpoint' => url('/api/broadcasting/auth'),
                'channel_prefix' => 'presence-notebook.',
                'client_events' => true,
            ],
            'limits' => [
                'ops_max_batch' => config('collab.ops.max_batch'),
                'op_max_payload_bytes' => config('collab.ops.max_payload_bytes'),
                'direct_upload_max_kb' => config('collab.assets.direct_max_kb'),
                'upload_max_mb' => config('collab.assets.max_mb'),
                'chunk_min_bytes' => config('collab.assets.chunk_min_bytes'),
                'chunk_max_bytes' => config('collab.assets.chunk_max_bytes'),
                'members_per_notebook' => config('collab.limits.members_per_notebook'),
                'pages_per_notebook' => config('collab.limits.pages_per_notebook'),
            ],
            // Latest Android app on /unduh, or null when none is published there.
            'app' => ($release = AppRelease::current()) ? $release + ['url' => route('download')] : null,
            'op_types' => config('collab.ops.types'),
            // PowerPoint and Word import, or null when this server cannot convert them.
            'convert' => OfficeConverter::enabled() ? ['extensions' => Conversion::EXTENSIONS, 'max_mb' => config('collab.convert.max_mb')] : null,
            // Summaries and flashcards from pages, or null when this server has no key for it.
            'ai' => NoteAi::offer(),
            // Pages shared as a story that plays in a browser.
            'stories' => ['max_pages' => config('collab.stories.max_pages'), 'max_mb' => config('collab.stories.max_mb')],
            // Sign in with Google, or null when it is off. The client ID is public: the app and the website send it to Google.
            'google' => ($clientId = GoogleAccount::clientId()) ? ['client_id' => $clientId] : null,
            'server_time' => now()->toIso8601String(),
        ]);
    }

    public function health(): JsonResponse
    {
        $checks = [];
        try {
            DB::select('select 1');
            $checks['database'] = 'ok';
        } catch (\Throwable) {
            $checks['database'] = 'fail';
        }
        try {
            Cache::put('health-check', 1, 10);
            $checks['cache'] = Cache::get('health-check') === 1 ? 'ok' : 'fail';
        } catch (\Throwable) {
            $checks['cache'] = 'fail';
        }
        $host = config('reverb.servers.reverb.host') === '0.0.0.0' ? '127.0.0.1' : config('reverb.servers.reverb.host');
        $socket = @fsockopen($host, (int) config('reverb.servers.reverb.port'), $errno, $errstr, 1);
        $checks['realtime'] = $socket ? 'ok' : 'down';
        if ($socket) {
            fclose($socket);
        }

        $healthy = $checks['database'] === 'ok' && $checks['cache'] === 'ok';

        return response()->json(['status' => $healthy ? 'ok' : 'fail', 'checks' => $checks], $healthy ? 200 : 503);
    }
}
