import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { catchError, debounceTime, distinctUntilChanged, map, of, switchMap, tap } from 'rxjs';
import { ChatMessage, Room } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { problemMessage } from '../../core/http/problem-detail';

/** Text split around the search term, so matches can be highlighted without innerHTML. */
export function highlightParts(text: string, term: string): { text: string; match: boolean }[] {
  const needle = term.trim();
  if (!needle) {
    return [{ text, match: false }];
  }
  const escaped = needle.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return text
    .split(new RegExp(`(${escaped})`, 'gi'))
    .filter((part) => part !== '')
    .map((part) => ({ text: part, match: part.toLowerCase() === needle.toLowerCase() }));
}

@Component({
  selector: 'app-search-dialog',
  imports: [
    DatePipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
  ],
  templateUrl: './search-dialog.html',
})
export class SearchDialog {
  protected readonly room = inject<Room>(MAT_DIALOG_DATA);
  protected readonly query = new FormControl('', { nonNullable: true });
  protected readonly results = signal<ChatMessage[] | null>(null);
  protected readonly searching = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly term = signal('');
  protected readonly highlight = highlightParts;

  constructor() {
    const api = inject(RoomsApi);
    // debounceTime: wait until the user pauses typing; switchMap: drop answers to older queries.
    this.query.valueChanges
      .pipe(
        map((value) => value.trim()),
        debounceTime(300),
        distinctUntilChanged(),
        tap((term) => {
          this.term.set(term);
          this.error.set(null);
          this.searching.set(term.length >= 2);
          if (term.length < 2) {
            this.results.set(null);
          }
        }),
        switchMap((term) =>
          term.length < 2
            ? of(null)
            : api.search(this.room.id, term).pipe(
                catchError((error: unknown) => {
                  this.error.set(problemMessage(error));
                  return of([]);
                }),
              ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((results) => {
        this.searching.set(false);
        if (results) {
          this.results.set(results);
        }
      });
  }
}
