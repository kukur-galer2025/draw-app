<?php

/** A comma-separated setting as a list. */
$list = fn (string $key, string $default): array => array_values(array_filter(array_map('trim', explode(',', (string) env($key, $default)))));

return [

    /*
    | Base URL used in invite links, e.g. https://draw.amania.id/i/{token}.
    */
    'public_url' => rtrim(env('COLLAB_PUBLIC_URL', env('APP_URL', 'http://localhost')), '/'),

    /*
    | Where the app connects for realtime. In production this is the public
    | host behind Nginx (wss://draw.amania.id:443) while Laravel itself
    | publishes to Reverb locally (REVERB_HOST=127.0.0.1, port 8080).
    */
    'realtime' => [
        'host' => env('COLLAB_WS_HOST', env('REVERB_HOST')),
        'port' => (int) env('COLLAB_WS_PORT', env('REVERB_PORT', 443)),
        'scheme' => env('COLLAB_WS_SCHEME', env('REVERB_SCHEME', 'https')),
    ],

    /*
    | Deep link scheme registered by the Android app.
    */
    'app_scheme' => env('COLLAB_APP_SCHEME', 'drawpaint'),
    'android_package' => env('COLLAB_ANDROID_PACKAGE', 'com.drawpaint.app'),

    /*
    | Contact shown on the privacy policy page (email or URL). Empty hides the line.
    */
    'privacy_contact' => env('PRIVACY_CONTACT', ''),

    /*
    | Broadcast events immediately (lowest latency) or through the queue
    | (smoother under heavy load; needs a queue worker).
    */
    'broadcast_now' => (bool) env('COLLAB_BROADCAST_NOW', true),

    /*
    | Ops whose JSON is at most this many bytes are pushed inside the
    | websocket event. Larger batches only announce the new seq range and
    | clients fetch them over HTTP. Keep below REVERB_MAX_REQUEST_SIZE.
    */
    'inline_ops_bytes' => (int) env('COLLAB_INLINE_OPS_BYTES', 6000),

    'ops' => [
        'max_batch' => (int) env('COLLAB_OPS_MAX_BATCH', 200),
        'max_payload_bytes' => (int) env('COLLAB_OPS_MAX_PAYLOAD', 65536),
        'page_size' => (int) env('COLLAB_OPS_PAGE_SIZE', 500),
        'max_page_size' => 2000,
        // Ops covered by a page snapshot are pruned after this many days.
        'keep_days' => (int) env('COLLAB_OPS_KEEP_DAYS', 7),
        'types' => [
            'stroke.add', 'stroke.remove', 'stroke.transform', 'stroke.recolor',
            'shape.add', 'text.add', 'text.update', 'image.add',
            'object.update', 'object.remove', 'object.order',
            'layer.clear', 'page.clear', 'selection.move',
            'undo', 'redo', 'mark.add',
        ],
    ],

    'limits' => [
        'notebooks_per_user' => (int) env('COLLAB_MAX_NOTEBOOKS', 500),
        'pages_per_notebook' => (int) env('COLLAB_MAX_PAGES', 1000),
        'members_per_notebook' => (int) env('COLLAB_MAX_MEMBERS', 50),
        'invites_per_notebook' => 50,
        'marks_per_recording' => 50000,
        'comments_per_notebook' => 5000,
        'page_text_lines' => 3000,
        'transcript_segments' => 10000,
    ],

    'assets' => [
        'disk' => env('COLLAB_ASSET_DISK', 'local'),
        // Single-request upload limit in KB (bigger files use chunked upload).
        'direct_max_kb' => (int) env('COLLAB_DIRECT_UPLOAD_KB', 20480),
        // Hard limit for a chunked upload, in MB.
        'max_mb' => (int) env('COLLAB_MAX_UPLOAD_MB', 512),
        'chunk_min_bytes' => 256 * 1024,
        'chunk_max_bytes' => 8 * 1024 * 1024,
        'stale_upload_hours' => 24,
        'kinds' => [
            'image' => ['image/png', 'image/jpeg', 'image/webp', 'image/gif'],
            'audio' => ['audio/aac', 'audio/mp4', 'audio/m4a', 'audio/x-m4a', 'audio/mpeg', 'audio/ogg', 'audio/webm', 'audio/wav', 'audio/x-wav'],
            'snapshot' => ['image/png', 'image/webp', 'application/octet-stream', 'application/zip', 'application/x-ora'],
            'thumbnail' => ['image/png', 'image/jpeg', 'image/webp'],
            'font' => ['font/ttf', 'font/otf', 'application/x-font-ttf', 'application/x-font-otf', 'application/octet-stream'],
        ],
        // Temporary URL lifetime for cloud disks (S3, R2, MinIO...).
        'url_minutes' => 30,
    ],

    /*
    | PowerPoint and Word to PDF. The address of the sandboxed LibreOffice service, e.g.
    | unix:///run/drawpaint-konversi.sock. Empty = the feature is off.
    */
    'convert' => [
        'address' => env('COLLAB_CONVERT_ADDRESS', ''),
        'max_mb' => (int) env('COLLAB_CONVERT_MAX_MB', 100),
        'timeout' => (int) env('COLLAB_CONVERT_TIMEOUT', 180),
        'keep_hours' => 6,
    ],

    /*
    | Summaries and flashcards by free AI services, tried in this order. A service without a key is skipped; without any
    | key the feature is off and the app hides it. Free quota is counted per model, so the next model or service takes over
    | when one is used up. The free tiers let some of them use the pages for training, which the app tells people first.
    */
    'ai' => [
        'services' => [
            'gemini' => [
                'name' => 'Google Gemini',
                'key' => (string) env('GEMINI_API_KEY', ''),
                'models' => $list('GEMINI_MODELS', 'gemini-3.5-flash-lite,gemini-3.1-flash-lite'),
            ],
            'groq' => [
                'name' => 'Groq',
                'url' => 'https://api.groq.com/openai/v1/chat/completions',
                'key' => (string) env('GROQ_API_KEY', ''),
                'models' => $list('GROQ_MODELS', 'qwen/qwen3.8-27b'),
                'max_images' => 3,
            ],
            'openrouter' => [
                'name' => 'OpenRouter',
                'url' => 'https://openrouter.ai/api/v1/chat/completions',
                'key' => (string) env('OPENROUTER_API_KEY', ''),
                'models' => $list('OPENROUTER_MODELS', 'particle-ai/particle-1:free,google/gemma-4-31b-it:free,openrouter/free'),
            ],
        ],
        // Seconds for one try and for all tries together. The app waits 100.
        'timeout' => (int) env('AI_TIMEOUT', 40),
        'patience' => 90,
        'daily_per_user' => (int) env('AI_DAILY_PER_USER', 30),
        'max_pages' => 10,
    ],

    // Pages shared by link that play back in a browser.
    'stories' => [
        'max_pages' => 20,
        'max_mb' => (int) env('COLLAB_STORY_MAX_MB', 150),
        'max_script_mb' => 12,
        'max_days' => 30,
        'per_user' => 50,
    ],

    'invites' => [
        'default_days' => 7,
        'max_days' => 365,
    ],

    'trash_days' => (int) env('COLLAB_TRASH_DAYS', 30),

    'google' => [
        'client_ids' => array_filter(array_map('trim', explode(',', (string) env('GOOGLE_CLIENT_ID', '')))),
    ],
];
