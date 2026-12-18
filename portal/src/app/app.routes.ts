import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';
import { customerRoleGuard, driverRoleGuard } from './core/auth/role.guard';
import { Login } from './pages/login/login';
import { ClientOrders } from './pages/client/orders/client-orders';
import { ClientNewOrder } from './pages/client/new-order/client-new-order';
import { DriverArea } from './pages/driver/driver-area/driver-area';
import { DriverDeliveries } from './pages/driver/deliveries/driver-deliveries';
import { DriverChat } from './pages/driver/chat/driver-chat';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: '/login' },
  { path: 'login', component: Login, title: 'Log in | Speedoh Portal' },
  {
    path: 'client/orders/new',
    component: ClientNewOrder,
    title: 'New order | Speedoh Client',
    canActivate: [authGuard, customerRoleGuard],
  },
  {
    path: 'client/orders',
    component: ClientOrders,
    title: 'Order history | Speedoh Client',
    canActivate: [authGuard, customerRoleGuard],
  },
  {
    path: 'driver',
    component: DriverArea,
    canActivate: [authGuard, driverRoleGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'deliveries' },
      { path: 'deliveries', component: DriverDeliveries, title: 'Deliveries | Speedoh Driver' },
      { path: 'chat', component: DriverChat, title: 'Chat | Speedoh Driver' },
    ],
  },
  { path: '**', redirectTo: '/login' },
];
