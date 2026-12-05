import { Observable, Subject } from 'rxjs';

/** Stands in for RealtimeService in unit tests: `push` plays the server. */
export class FakeRealtime {
  private readonly topics = new Map<string, Subject<unknown>>();
  private readonly reconnectedSubject = new Subject<void>();
  readonly reconnected = this.reconnectedSubject.asObservable();
  readonly published: { destination: string; body: unknown }[] = [];

  watch<T>(destination: string): Observable<T> {
    return this.topic(destination).asObservable() as Observable<T>;
  }

  publish(destination: string, body: unknown): boolean {
    this.published.push({ destination, body });
    return true;
  }

  push(destination: string, body: unknown): void {
    this.topic(destination).next(body);
  }

  reconnect(): void {
    this.reconnectedSubject.next();
  }

  private topic(destination: string): Subject<unknown> {
    let subject = this.topics.get(destination);
    if (!subject) {
      subject = new Subject<unknown>();
      this.topics.set(destination, subject);
    }
    return subject;
  }
}
