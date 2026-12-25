<?php

namespace Tests\Feature;

use App\Collab\ConversionFailed;
use App\Collab\OfficeConverter;
use App\Jobs\ConvertDocument;
use App\Models\Conversion;
use Illuminate\Support\Facades\Queue;
use Illuminate\Testing\TestResponse;
use Tests\TestCase;

class ConversionTest extends TestCase
{
    private const DOCX = "PK\x03\x04isi dokumen";

    protected function setUp(): void
    {
        parent::setUp();
        config(['collab.convert.address' => 'tcp://127.0.0.1:1']);
    }

    /** Replaces LibreOffice: "converts" by writing a PDF that contains the document. */
    private function fakeConverter(?\Throwable $problem = null): void
    {
        $this->app->instance(OfficeConverter::class, new class($problem) extends OfficeConverter
        {
            public function __construct(private ?\Throwable $problem) {}

            public function convert(string $source, string $extension, string $target): void
            {
                if ($this->problem) {
                    throw $this->problem;
                }
                file_put_contents($target, "%PDF-1.7 {$extension} ".file_get_contents($source).' %%EOF');
            }
        });
    }

    private function start(string $body, string $extension = 'docx'): string
    {
        return $this->postJson('/api/v1/conversions', ['extension' => $extension, 'size' => strlen($body)])->assertCreated()->json('id');
    }

    private function send(string $id, string $bytes, int $offset): TestResponse
    {
        return $this->call('PUT', "/api/v1/conversions/{$id}/content?offset={$offset}", server: ['CONTENT_TYPE' => 'application/octet-stream', 'HTTP_ACCEPT' => 'application/json'], content: $bytes);
    }

    public function test_document_is_uploaded_in_pieces_converted_downloaded_and_removed(): void
    {
        $this->fakeConverter();
        $this->as($this->user());
        $id = $this->start(self::DOCX);

        $this->send($id, substr(self::DOCX, 0, 6), 0)->assertOk()->assertJson(['status' => 'uploading', 'received' => 6]);
        // The same piece again after a lost answer is ignored; a gap is refused.
        $this->send($id, substr(self::DOCX, 0, 6), 0)->assertOk()->assertJson(['received' => 6]);
        $this->send($id, 'x', 9)->assertUnprocessable();
        $this->get("/api/v1/conversions/{$id}/pdf")->assertNotFound();
        $this->send($id, substr(self::DOCX, 6), 6)->assertOk()->assertJson(['status' => 'done']);

        $pdf = $this->get("/api/v1/conversions/{$id}/pdf")->assertOk()->assertHeader('Content-Type', 'application/pdf');
        $this->assertSame('%PDF-1.7 docx '.self::DOCX.' %%EOF', file_get_contents($pdf->getFile()->getPathname()));
        Conversion::disk()->assertMissing("conversions/{$id}/masuk.docx");

        $this->deleteJson("/api/v1/conversions/{$id}")->assertOk();
        $this->assertSame([], Conversion::disk()->allFiles('conversions'));
        $this->getJson("/api/v1/conversions/{$id}")->assertNotFound();
    }

    public function test_only_the_owner_sees_a_document(): void
    {
        $this->fakeConverter();
        $this->as($this->user());
        $id = $this->start(self::DOCX);
        $this->send($id, self::DOCX, 0)->assertJson(['status' => 'done']);

        $this->as($this->user());
        $this->getJson("/api/v1/conversions/{$id}")->assertNotFound();
        $this->getJson("/api/v1/conversions/{$id}/pdf")->assertNotFound();
        $this->deleteJson("/api/v1/conversions/{$id}")->assertNotFound();
        $this->send($id, 'x', 0)->assertNotFound();
    }

    public function test_locked_and_renamed_files_are_explained_without_converting(): void
    {
        Queue::fake();
        $this->as($this->user());
        foreach (["\xD0\xCF\x11\xE0terkunci" => 'kata sandi', '%PDF-1.7 bukan word' => 'bukan dokumen'] as $body => $reason) {
            $res = $this->send($this->start($body), $body, 0)->assertOk()->assertJson(['status' => 'failed']);
            $this->assertStringContainsString($reason, $res->json('error'));
        }
        Queue::assertNothingPushed();
        $this->assertSame([], Conversion::disk()->allFiles('conversions'));
    }

    public function test_a_document_libreoffice_cannot_read_reports_why(): void
    {
        $this->fakeConverter(new ConversionFailed('Dokumen ini tidak bisa diubah ke PDF.'));
        $this->as($this->user());
        $id = $this->start(self::DOCX);
        $this->send($id, self::DOCX, 0)->assertJson(['status' => 'failed', 'error' => 'Dokumen ini tidak bisa diubah ke PDF.']);
    }

    public function test_cancelling_a_running_conversion_ends_quietly_and_leaves_nothing(): void
    {
        $this->as($user = $this->user());
        // LibreOffice finishes after the cancel, or our half of the files is already gone.
        foreach ([null, new \ErrorException('filesize(): stat failed'), new ConversionFailed('Rusak.')] as $problem) {
            $c = Conversion::create(['user_id' => $user->id, 'extension' => 'docx', 'size' => 5, 'status' => 'queued']);
            Conversion::disk()->put($c->sourcePath(), 'PK...');
            (new ConvertDocument($c))->handle(new class($c, $problem) extends OfficeConverter
            {
                public function __construct(private Conversion $c, private ?\Throwable $problem) {}

                public function convert(string $source, string $extension, string $target): void
                {
                    Conversion::find($this->c->id)->delete();
                    Conversion::disk()->put($this->c->pdfPath(), '%PDF');
                    if ($this->problem) {
                        throw $this->problem;
                    }
                }
            });
        }
        $this->assertSame(0, Conversion::count());
        $this->assertSame([], Conversion::disk()->allFiles('conversions'));
    }

    public function test_an_unavailable_service_fails_after_the_last_try(): void
    {
        $this->as($user = $this->user());
        $c = Conversion::create(['user_id' => $user->id, 'extension' => 'pptx', 'size' => 5, 'status' => 'queued']);
        Conversion::disk()->put($c->sourcePath(), 'PK...');
        try {
            (new ConvertDocument($c))->handle(new OfficeConverter);
            $this->fail('Harus gagal: tidak ada layanan di port 1.');
        } catch (\RuntimeException $e) {
            (new ConvertDocument($c))->failed($e);
        }
        $this->getJson("/api/v1/conversions/{$c->id}")->assertJson(['status' => 'failed']);
        Conversion::disk()->assertMissing($c->sourcePath());
    }

    public function test_limits(): void
    {
        Queue::fake();
        $this->as($this->user());
        $this->postJson('/api/v1/conversions', ['extension' => 'exe', 'size' => 5])->assertUnprocessable();
        $this->postJson('/api/v1/conversions', ['extension' => 'pptx', 'size' => 101 * 1024 * 1024])->assertUnprocessable()->assertJsonFragment(['File terlalu besar. Maksimal 100 MB.']);
        $id = $this->start('PK');
        $this->send($id, 'PKPKPK', 0)->assertUnprocessable();
        $this->start('PK');
        $this->start('PK');
        $this->postJson('/api/v1/conversions', ['extension' => 'pptx', 'size' => 5])->assertTooManyRequests();
        // Uploads that stopped halfway make room again.
        $this->travel(11)->minutes();
        $this->start('PK');
        $this->assertSame(1, Conversion::count());
    }

    public function test_config_tells_the_app_whether_conversion_is_available(): void
    {
        $this->getJson('/api/v1/config')->assertJsonPath('convert.max_mb', 100)->assertJsonPath('convert.extensions.0', 'pptx');
        config(['collab.convert.address' => '']);
        $this->getJson('/api/v1/config')->assertJsonPath('convert', null);
        $this->as($this->user())->postJson('/api/v1/conversions', ['extension' => 'pptx', 'size' => 5])->assertServiceUnavailable();
    }

    public function test_leftovers_and_deleted_accounts_leave_no_files(): void
    {
        Queue::fake();
        $this->as($this->user());
        $this->send($this->start(self::DOCX), self::DOCX, 0)->assertJson(['status' => 'queued', 'ahead' => 0]);
        $this->travel(5)->hours();
        $this->artisan('schedule:test', ['--name' => 'conversions-prune'])->assertSuccessful();
        $this->assertSame(1, Conversion::count());
        $this->travel(2)->hours();
        $this->artisan('schedule:test', ['--name' => 'conversions-prune'])->assertSuccessful();
        $this->assertSame(0, Conversion::count());
        $this->assertSame([], Conversion::disk()->allFiles('conversions'));

        $user = $this->user(['password' => 'rahasia123']);
        $token = $user->createToken('HP')->plainTextToken;
        $this->app['auth']->forgetGuards();
        $c = Conversion::create(['user_id' => $user->id, 'extension' => 'pptx', 'size' => 5, 'status' => 'done']);
        Conversion::disk()->put($c->pdfPath(), '%PDF');
        $this->deleteJson('/api/v1/me', ['password' => 'rahasia123'], ['Authorization' => "Bearer {$token}"])->assertOk();
        $this->assertSame([], Conversion::disk()->allFiles('conversions'));
    }
}
