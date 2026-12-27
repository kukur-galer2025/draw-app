<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Notebook;
use DateTimeImmutable;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;
use Illuminate\Validation\ValidationException;

/**
 * Study data: each member's own flashcards, exam dates, marked moments, reminders and cleared question marks. Only
 * synced between the same user's devices. A device sends the version it merged with; if another device saved in the
 * meantime the answer is 409 with the current data, so nothing is overwritten.
 *
 * Cards with written text are kept apart in "typed": app 0.10 and older only know cards cut out of a page and would
 * drop the others when saving. App 0.11 and older know neither "reminders" nor "cleared". A request without one of
 * these leaves it as it is.
 */
class StudyController extends Controller
{
    public const MAX_CARDS = 5000;

    public const MAX_CARD_TEXT = 2000;

    public const MAX_EXAMS = 12;

    public const MAX_RECORDINGS = 2000;

    public const MAX_MOMENTS = 500;

    public const MAX_REMINDERS = 200;

    public const MAX_REMINDER_TEXT = 160;

    public const MAX_CLEARED = 1000;

    public function show(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $member = $notebook->members()->where('user_id', $request->user()->id)->firstOrFail();

        return response()->json($this->payload($member->study, (int) $member->study_version));
    }

    public function update(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'base_version' => ['required', 'integer', 'min:0'],
            'cards' => ['present', 'array', 'max:'.self::MAX_CARDS],
            'typed' => ['sometimes', 'array', 'max:'.self::MAX_CARDS],
            'exams' => ['present', 'array', 'max:'.self::MAX_EXAMS],
            'exams.*.title' => ['required', 'string', 'max:40'],
            'exams.*.date' => ['required', 'date_format:Y-m-d'],
            'moments' => ['present', 'array', 'max:'.self::MAX_RECORDINGS],
            'reminders' => ['sometimes', 'array', 'max:'.self::MAX_REMINDERS],
            'cleared' => ['sometimes', 'array', 'max:'.self::MAX_CLEARED],
        ]);
        $study = [
            // Checked by hand: wildcard rules on thousands of cards take seconds.
            'cards' => array_map(fn (mixed $c) => $this->card($c), array_values($request->input('cards'))),
            'typed' => $request->has('typed') ? array_map(fn (mixed $c) => $this->card($c, written: true), array_values($request->input('typed'))) : null,
            'exams' => array_map(fn (array $e) => ['title' => $e['title'], 'date' => $e['date']], array_values($data['exams'])),
            'moments' => $this->moments($request->input('moments')),
            'reminders' => $request->has('reminders') ? array_map(fn (mixed $r) => $this->reminder($r), array_values($request->input('reminders'))) : null,
            'cleared' => $request->has('cleared') ? $this->cleared($request->input('cleared')) : null,
        ];

        [$saved, $version, $conflict] = DB::transaction(function () use ($notebook, $request, $data, $study) {
            $member = $notebook->members()->where('user_id', $request->user()->id)->lockForUpdate()->firstOrFail();
            if ((int) $member->study_version !== $data['base_version']) {
                return [$member->study, (int) $member->study_version, true];
            }
            foreach (['typed', 'reminders', 'cleared'] as $part) {
                $study[$part] ??= $member->study[$part] ?? [];
            }
            $member->study = $study;
            $member->study_version = $data['base_version'] + 1;
            $member->save();

            return [$member->study, (int) $member->study_version, false];
        });

        return $conflict
            ? response()->json(['message' => 'Data belajar sudah diubah di perangkat lain.', 'code' => 'study_conflict'] + $this->payload($saved, $version), 409)
            : response()->json($this->payload($saved, $version));
    }

    /**
     * @param  bool  $written  a side may be text instead of an area on its page
     * @return array<string, mixed>
     */
    private function card(mixed $c, bool $written = false): array
    {
        $isSide = fn (mixed $s) => $this->isSide($s) || ($written && $this->isText($s));
        $valid = is_array($c)
            && $this->isKey($c['id'] ?? null)
            && $isSide($c['front'] ?? null)
            && $isSide($c['back'] ?? null)
            && ! array_filter(['created', 'due', 'interval', 'ease', 'reps', 'lapses'], fn (string $k) => ! is_numeric($c[$k] ?? null) || $c[$k] < 0);
        if (! $valid) {
            throw ValidationException::withMessages(['cards' => 'Ada kartu hafalan yang isinya tidak lengkap.']);
        }

        return [
            'id' => $c['id'],
            'front' => $this->side($c['front']),
            'back' => $this->side($c['back']),
            'created' => (int) $c['created'],
            'due' => (int) $c['due'],
            'interval' => (int) $c['interval'],
            'ease' => (float) $c['ease'],
            'reps' => (int) $c['reps'],
            'lapses' => (int) $c['lapses'],
        ];
    }

    /**
     * @return array{id: string, text: string, at: string, page: string, l: float, t: float, r: float, b: float, repeat: string, done: bool, from?: string}
     */
    private function reminder(mixed $r): array
    {
        // Empty strings arrive as null: no page left, no repetition.
        $valid = is_array($r)
            && $this->isKey($r['id'] ?? null)
            && is_string($r['text'] ?? null) && mb_strlen($r['text']) <= self::MAX_REMINDER_TEXT
            && is_string($r['at'] ?? null) && $this->isTime($r['at'])
            && (! isset($r['from']) || (is_string($r['from']) && $this->isTime($r['from'])))
            && (! isset($r['page']) || $this->isKey($r['page']))
            && in_array($r['repeat'] ?? '', ['', 'day', 'week', 'month'], true)
            && ! array_filter(['l', 't', 'r', 'b'], fn (string $k) => ! is_numeric($r[$k] ?? null));
        if (! $valid) {
            throw ValidationException::withMessages(['reminders' => 'Ada pengingat yang isinya tidak lengkap.']);
        }

        return [
            'id' => $r['id'],
            'text' => $r['text'],
            'at' => $r['at'],
            'page' => $r['page'] ?? '',
            'l' => (float) $r['l'],
            't' => (float) $r['t'],
            'r' => (float) $r['r'],
            'b' => (float) $r['b'],
            'repeat' => $r['repeat'] ?? '',
            'done' => (bool) ($r['done'] ?? false),
        ] + (isset($r['from']) ? ['from' => $r['from']] : []);
    }

    /** "2027-01-08T10:00", and a day that exists. */
    private function isTime(string $v): bool
    {
        $time = DateTimeImmutable::createFromFormat('!Y-m-d\TH:i', $v);

        return $time !== false && $time->format('Y-m-d\TH:i') === $v;
    }

    /**
     * @param  array<array-key, mixed>  $keys
     * @return list<string>
     */
    private function cleared(array $keys): array
    {
        if (array_filter($keys, fn (mixed $k) => ! is_string($k) || $k === '' || strlen($k) > 80)) {
            throw ValidationException::withMessages(['cleared' => 'Tanda tanya tidak valid.']);
        }

        return array_values(array_unique($keys));
    }

    private function isKey(mixed $v): bool
    {
        return is_string($v) && $v !== '' && strlen($v) <= 64;
    }

    private function isSide(mixed $s): bool
    {
        return is_array($s) && $this->isKey($s['page'] ?? null)
            && is_numeric($s['l'] ?? null) && is_numeric($s['t'] ?? null)
            && is_numeric($s['r'] ?? null) && is_numeric($s['b'] ?? null)
            && $s['r'] > $s['l'] && $s['b'] > $s['t'];
    }

    private function isText(mixed $s): bool
    {
        return is_array($s) && $this->isKey($s['page'] ?? null)
            && is_string($s['text'] ?? null) && $s['text'] !== '' && mb_strlen($s['text']) <= self::MAX_CARD_TEXT;
    }

    /**
     * @param  array<string, mixed>  $s
     * @return array{page: string, text: string}|array{page: string, l: float, t: float, r: float, b: float}
     */
    private function side(array $s): array
    {
        if (isset($s['text'])) {
            return ['page' => $s['page'], 'text' => (string) $s['text']];
        }

        return ['page' => $s['page'], 'l' => (float) $s['l'], 't' => (float) $s['t'], 'r' => (float) $s['r'], 'b' => (float) $s['b']];
    }

    /**
     * @param  array<array-key, mixed>  $moments
     * @return array<string, list<int>>
     */
    private function moments(array $moments): array
    {
        $out = [];
        foreach ($moments as $recording => $times) {
            $valid = $this->isKey((string) $recording) && is_array($times) && count($times) <= self::MAX_MOMENTS
                && ! array_filter($times, fn (mixed $t) => ! is_int($t) || $t < 0);
            if (! $valid) {
                throw ValidationException::withMessages(['moments' => 'Tanda rekaman tidak valid.']);
            }
            $out[(string) $recording] = array_values($times);
        }

        return $out;
    }

    /**
     * @param  array<string, mixed>|null  $study
     * @return array{cards: array<int, mixed>, typed: array<int, mixed>, exams: array<int, mixed>, moments: object, reminders: array<int, mixed>, cleared: array<int, string>, version: int}
     */
    private function payload(?array $study, int $version): array
    {
        return [
            'cards' => $study['cards'] ?? [],
            'typed' => $study['typed'] ?? [],
            'exams' => $study['exams'] ?? [],
            // An empty map must stay an object in JSON.
            'moments' => (object) ($study['moments'] ?? []),
            'reminders' => $study['reminders'] ?? [],
            'cleared' => $study['cleared'] ?? [],
            'version' => $version,
        ];
    }
}
