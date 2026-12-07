import { Routes } from '@angular/router';
import { authGuard, guestGuard } from './core/auth/auth.guards';

// Every page is lazy-loaded, so the login screen doesn't download the chat code.
export const routes: Routes = [
  {
    path: 'login',
    title: 'Sign in · SmartChat',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/login-page').then((m) => m.LoginPage),
  },
  {
    path: 'register',
    title: 'Create account · SmartChat',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/register-page').then((m) => m.RegisterPage),
  },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./features/shell/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'rooms' },
      {
        path: 'rooms',
        title: 'SmartChat',
        loadComponent: () => import('./features/rooms/rooms-home').then((m) => m.RoomsHome),
      },
      {
        path: 'rooms/:roomId',
        title: 'Room · SmartChat',
        loadComponent: () => import('./features/rooms/room-page').then((m) => m.RoomPage),
      },
      {
        path: 'dm/:userId',
        title: 'Direct message · SmartChat',
        loadComponent: () => import('./features/dm/dm-page').then((m) => m.DmPage),
      },
      {
        path: 'profile',
        title: 'Your profile · SmartChat',
        loadComponent: () => import('./features/profile/profile-page').then((m) => m.ProfilePage),
      },
      {
        path: 'billing',
        title: 'Premium & payments · SmartChat',
        loadComponent: () => import('./features/billing/billing-page').then((m) => m.BillingPage),
      },
      {
        path: 'billing/checkout/:sessionId',
        title: 'Checkout · SmartChat',
        loadComponent: () =>
          import('./features/billing/simulated-checkout').then((m) => m.SimulatedCheckout),
      },
      {
        path: 'invite/:token',
        title: 'Joining room · SmartChat',
        loadComponent: () => import('./features/rooms/accept-invite').then((m) => m.AcceptInvite),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
