import { Component, inject } from '@angular/core';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { MatTooltipModule } from '@angular/material/tooltip';
import { NotificationType } from '../../core/api/models';
import { timeAgo } from '../../core/ui/time';
import { NotificationStore } from './notification-store';

const ICONS: Record<NotificationType, string> = {
  DIRECT_MESSAGE: 'chat',
  JOIN_REQUEST: 'person_add',
  JOIN_APPROVED: 'how_to_reg',
  JOIN_REJECTED: 'block',
  PAYMENT_SUCCEEDED: 'workspace_premium',
};

@Component({
  selector: 'app-notification-bell',
  imports: [MatBadgeModule, MatButtonModule, MatIconModule, MatMenuModule, MatTooltipModule],
  templateUrl: './notification-bell.html',
})
export class NotificationBell {
  protected readonly store = inject(NotificationStore);
  protected readonly timeAgo = timeAgo;

  protected icon(type: NotificationType): string {
    return ICONS[type] ?? 'notifications';
  }
}
