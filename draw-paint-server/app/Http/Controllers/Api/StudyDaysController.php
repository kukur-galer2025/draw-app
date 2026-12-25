<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\StudyLog;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

/** Study statistics of the signed-in user, kept per device and added up by the app: [reviewed, remembered, focus minutes?]. */
class StudyDaysController extends Controller
{
    public const MAX_DAYS = 400;

    public const MAX_DEVICES = 20;

    public function show(Request $request): JsonResponse
    {
        return response()->json(['devices' => (object) StudyLog::where('user_id', $request->user()->id)->get()
            ->mapWithKeys(fn (StudyLog $log) => [$log->device => (object) $log->days])->all()]);
    }

    public function update(Request $request): JsonResponse
    {
        $data = $request->validate([
            'device' => ['required', 'string', 'regex:/^[A-Za-z0-9-]{8,64}$/'],
            'days' => ['present', 'array', 'max:'.self::MAX_DAYS],
        ]);
        $days = [];
        foreach ($data['days'] as $day => $n) {
            $valid = preg_match('/^\d{4}-\d{2}-\d{2}$/', (string) $day) && is_array($n) && in_array(count($n), [2, 3], true)
                && is_int($n[0] ?? null) && is_int($n[1] ?? null) && $n[1] >= 0 && $n[0] >= $n[1] && $n[0] <= 100000
                && is_int($n[2] ?? 0) && ($n[2] ?? 0) >= 0 && ($n[2] ?? 0) <= 1440;
            if (! $valid) {
                throw ValidationException::withMessages(['days' => 'Statistik belajar tidak valid.']);
            }
            $days[$day] = array_values($n);
        }

        $user = $request->user();
        StudyLog::updateOrCreate(['user_id' => $user->id, 'device' => $data['device']], ['days' => $days])->touch();
        // Phones that were replaced long ago make room for new ones.
        StudyLog::where('user_id', $user->id)
            ->whereNotIn('id', StudyLog::where('user_id', $user->id)->orderByDesc('updated_at')->orderByDesc('id')->limit(self::MAX_DEVICES)->pluck('id'))
            ->delete();

        return $this->show($request);
    }
}
