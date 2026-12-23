import { Routes } from '@angular/router';
import { Landing } from './pages/landing/landing';
import { Login } from './pages/login/login';
import { Orders } from './pages/orders/orders';
import { Fleet } from './pages/fleet/fleet';
import { Chat } from './pages/chat/chat';
import { LiveTracking } from './pages/live-tracking/live-tracking';
import { AutomationCreate } from './pages/automation-create/automation-create';
import { AutomationJobs } from './pages/automation-jobs/automation-jobs';
import { AutomationReportDetail } from './pages/automation-report-detail/automation-report-detail';
import { AutomationTestReports } from './pages/automation-test-reports/automation-test-reports';
import { authGuard } from './core/auth/auth.guard';

export const routes: Routes = [
  { path: '', component: Landing, title: 'Speedoh Fleet | Moving Made Fast & Reliable' },
  { path: 'login', component: Login, title: 'Log in | Speedoh Fleet' },
  {
    path: 'orders',
    component: Orders,
    title: 'Orders | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'fleet',
    component: Fleet,
    title: 'Vehicles | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'chat',
    component: Chat,
    title: 'Chat | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'live-tracking',
    component: LiveTracking,
    title: 'Live tracking | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'automation/create',
    component: AutomationCreate,
    title: 'Create Automation Test | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'automation/jobs',
    component: AutomationJobs,
    title: 'Automation Reports | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'automation/tests/:jobId/reports/:reportId',
    component: AutomationReportDetail,
    title: 'Report | Speedoh Admin',
    canActivate: [authGuard],
  },
  {
    path: 'automation/tests/:jobId',
    component: AutomationTestReports,
    title: 'Test Reports | Speedoh Admin',
    canActivate: [authGuard],
  },
  { path: '**', redirectTo: '' },
];
