<?php

namespace Tests\Feature;

use App\Models\PaperTemplate;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Storage;
use Tests\TestCase;

class PaperTemplateTest extends TestCase
{
    private function form(string $id = 'tpl_11aa-22bb', ?UploadedFile $file = null): array
    {
        return [
            'id' => $id,
            'name' => 'Laporan praktikum',
            'paper' => json_encode(['size' => 'A4', 'style' => 'plain']),
            'created_at' => 1700000000000,
            'file' => $file ?? UploadedFile::fake()->image('page.png', 40, 56),
        ];
    }

    private function send(array $form)
    {
        return $this->post('/api/v1/templates', $form, ['Accept' => 'application/json']);
    }

    public function test_templates_follow_the_user_to_other_devices(): void
    {
        $user = $this->user();
        $this->as($user)->send($this->form())->assertCreated()->assertJsonPath('data.paper.size', 'A4');
        // Sent again after a lost answer.
        $this->send($this->form())->assertOk();

        $this->getJson('/api/v1/templates')->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', 'tpl_11aa-22bb')
            ->assertJsonPath('data.0.created_at', 1700000000000)
            ->assertJsonPath('deleted', []);
        $this->get('/api/v1/templates/tpl_11aa-22bb/image')->assertOk()->assertHeader('Content-Type', 'image/png');
    }

    public function test_a_deleted_template_stays_deleted_everywhere(): void
    {
        $user = $this->user();
        $this->as($user)->send($this->form())->assertCreated();
        $path = PaperTemplate::sole()->path;

        $this->deleteJson('/api/v1/templates/tpl_11aa-22bb')->assertOk();
        $this->deleteJson('/api/v1/templates/tpl_11aa-22bb')->assertOk();

        Storage::disk('local')->assertMissing($path);
        $this->getJson('/api/v1/templates')->assertJsonPath('data', [])->assertJsonPath('deleted', ['tpl_11aa-22bb']);
        $this->send($this->form())->assertGone();
        $this->getJson('/api/v1/templates/tpl_11aa-22bb/image')->assertNotFound();
    }

    public function test_templates_are_private(): void
    {
        $this->as($this->user())->send($this->form())->assertCreated();

        $this->as($this->user())->getJson('/api/v1/templates')->assertJsonPath('data', []);
        $this->getJson('/api/v1/templates/tpl_11aa-22bb/image')->assertNotFound();
        $this->deleteJson('/api/v1/templates/tpl_11aa-22bb')->assertNotFound();
        // The same id on another account is a separate template.
        $this->send($this->form())->assertCreated();
        $this->assertSame(2, PaperTemplate::count());
    }

    public function test_bad_templates_are_rejected(): void
    {
        $this->as($this->user());
        $this->send($this->form('../../etc'))->assertUnprocessable()->assertJsonValidationErrors('id');
        $this->send($this->form(file: UploadedFile::fake()->createWithContent('page.png', '<?php echo 1;')))->assertUnprocessable();
        $this->assertSame(0, PaperTemplate::count());
    }

    public function test_deleting_the_account_removes_template_files(): void
    {
        $user = $this->user(['password' => bcrypt('rahasia-123')]);
        $this->as($user)->send($this->form())->assertCreated();
        $path = PaperTemplate::sole()->path;

        $this->deleteJson('/api/v1/me', ['password' => 'rahasia-123'])->assertOk();

        Storage::disk('local')->assertMissing($path);
        $this->assertSame(0, PaperTemplate::withTrashed()->count());
    }
}
