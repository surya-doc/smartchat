import { DatePipe } from '@angular/common';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { RouterLink } from '@angular/router';
import { UsersApi } from '../../core/api/users-api';
import { formatBytes } from '../../core/ui/files';
import { Notifier } from '../../core/ui/notifier';
import { UserAvatar } from '../../shared/user-avatar';
import { ProfileStore } from './profile-store';

const MAX_BIO_LENGTH = 160; // UpdateProfileRequest on the backend
const MAX_AVATAR_BYTES = 5 * 1024 * 1024; // app.files.avatar-max-upload-size

/** /profile: your photo, bio, account details and plan. */
@Component({
  selector: 'app-profile-page',
  host: { class: 'page' },
  imports: [
    DatePipe,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    UserAvatar,
  ],
  templateUrl: './profile-page.html',
  styleUrl: './profile-page.scss',
})
export class ProfilePage {
  private readonly api = inject(UsersApi);
  private readonly notifier = inject(Notifier);
  protected readonly store = inject(ProfileStore);
  protected readonly me = this.store.me;

  protected readonly bio = new FormControl('', {
    nonNullable: true,
    validators: Validators.maxLength(MAX_BIO_LENGTH),
  });
  protected readonly maxBio = MAX_BIO_LENGTH;
  protected readonly savingBio = signal(false);
  protected readonly uploadingPhoto = signal(false);
  protected readonly photoError = signal<string | null>(null);
  private readonly bioValue = signal('');
  protected readonly bioChanged = computed(
    () => this.bioValue().trim() !== (this.me()?.bio ?? '').trim(),
  );
  protected readonly uploadLimit = computed(() => formatBytes(this.me()?.uploadLimitBytes ?? 0));

  constructor() {
    this.bio.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.bioValue.set(value));
    // Fill the form once the profile has loaded (and again after it's saved).
    effect(() => {
      const bio = this.me()?.bio ?? '';
      if (!this.bio.dirty || this.bio.value.trim() === bio) {
        this.bio.reset(bio);
      }
    });
  }

  protected onPhotoChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    if (file.size > MAX_AVATAR_BYTES) {
      this.photoError.set(
        `That image is too large. Use one under ${formatBytes(MAX_AVATAR_BYTES)}.`,
      );
      return;
    }
    this.photoError.set(null);
    this.uploadingPhoto.set(true);
    this.api.uploadAvatar(file).subscribe({
      next: (me) => {
        this.store.set(me);
        this.uploadingPhoto.set(false);
        this.notifier.success('Profile photo updated');
      },
      error: () => this.uploadingPhoto.set(false), // the error interceptor shows why
    });
  }

  protected removePhoto(): void {
    this.api.removeAvatar().subscribe((me) => {
      this.store.set(me);
      this.notifier.success('Profile photo removed');
    });
  }

  protected saveBio(): void {
    if (this.bio.invalid || this.savingBio()) {
      return;
    }
    this.savingBio.set(true);
    this.api.updateProfile(this.bio.value.trim()).subscribe({
      next: (me) => {
        this.savingBio.set(false);
        this.store.set(me);
        this.bio.reset(me.bio ?? '');
        this.notifier.success('Bio saved');
      },
      error: () => this.savingBio.set(false),
    });
  }
}
