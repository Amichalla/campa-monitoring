import { Routes } from '@angular/router';
import { authGuard, roleGuard } from './core/guards/auth.guards';
import { NATIONAL, TPME } from './core/models/models';

const insp = () => import('./features/inspections/inspections/inspections.component');
const inspNew = () => import('./features/inspections/inspection-new/inspection-new.component');
const notif = () => import('./features/account/notifications/notifications.component');
const profile = () => import('./features/account/profile/profile.component');
const usersGuard = roleGuard('NATIONAL_ADMIN', 'FACILITATOR', 'STATE_REVIEWER');

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./features/auth/login/login.component').then((m) => m.LoginComponent), title: 'Sign in · CAMPA TPM&E' },
  {
    path: '',
    loadComponent: () => import('./layout/shell/shell.component').then((m) => m.ShellComponent),
    canActivate: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      { path: 'dashboard', loadComponent: () => import('./features/dashboard/home/home.component').then((m) => m.HomeComponent), title: 'Dashboard · CAMPA M&E' },
      { path: 'dashboard/overview', loadComponent: () => import('./features/dashboard/dashboard/dashboard.component').then((m) => m.DashboardComponent), title: 'Inspection analytics · CAMPA M&E' },
      { path: 'dashboard/details/:metric', loadComponent: () => import('./features/dashboard/dashboard-details/dashboard-details.component').then((m) => m.DashboardDetailsComponent), title: 'Dashboard details · CAMPA M&E' },
      {
        path: 'inspections',
        canActivate: [roleGuard(...TPME, ...NATIONAL, 'STATE_REVIEWER', 'DFO')],
        children: [
          { path: '', loadComponent: () => insp().then((m) => m.InspectionsComponent), title: 'Site inspections' },
          { path: 'approved', loadComponent: () => insp().then((m) => m.InspectionsComponent), data: { approved: true }, title: 'Monitored activities' },
          { path: 'new', loadComponent: () => inspNew().then((m) => m.InspectionNewComponent), title: 'New inspection' },
          { path: ':id', loadComponent: () => import('./features/inspections/inspection-detail/inspection-detail.component').then((m) => m.InspectionDetailComponent), title: 'Inspection logbook' },
        ],
      },
      {
        path: 'packages',
        canActivate: [roleGuard(...TPME, ...NATIONAL, 'STATE_REVIEWER')],
        children: [
          { path: '', loadComponent: () => import('./features/monitoring/package-list/package-list.component').then((m) => m.PackageListComponent), title: 'Monitoring packages' },
          { path: ':id', loadComponent: () => import('./features/monitoring/package-detail/package-detail.component').then((m) => m.PackageDetailComponent), title: 'Monitoring package' },
        ],
      },
      { path: 'entities', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER')], loadComponent: () => import('./features/entities/entities.component').then((m) => m.EntitiesComponent), title: 'Monitoring Entities' },
      {
        path: 'assignments',
        canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER', 'FACILITATOR')],
        children: [
          { path: '', loadComponent: () => import('./features/assignments/assignment-list/assignment-list.component').then((m) => m.AssignmentListComponent), title: 'Monitoring Entity assignments' },
          { path: ':id', loadComponent: () => import('./features/assignments/assignment-detail/assignment-detail.component').then((m) => m.AssignmentDetailComponent), title: 'Assignment' },
        ],
      },
      { path: 'team-work', canActivate: [roleGuard('NATIONAL_ADMIN', 'FACILITATOR', 'TEAM_LEAD')], loadComponent: () => import('./features/team-work/team-work.component').then((m) => m.TeamWorkComponent), title: 'Team work & reassignment' },
      { path: 'ranking', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER', 'FACILITATOR')], loadComponent: () => import('./features/reports-ranking/performance-ranking.component').then((m) => m.PerformanceRankingComponent), title: 'Performance & ranking' },
      { path: 'audit', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER')], loadComponent: () => import('./features/audit/audit.component').then((m) => m.AuditComponent), title: 'Audit trail' },
      { path: 'schedules', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER')], loadComponent: () => import('./features/monitoring/schedules/schedules.component').then((m) => m.SchedulesComponent), title: 'Selection schedule' },
      { path: 'reports', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER')], loadComponent: () => import('./features/monitoring/approved-reports/approved-reports.component').then((m) => m.ApprovedReportsComponent), title: 'Approved TPM&E reports' },
      {
        path: 'logframes',
        canActivate: [roleGuard(...NATIONAL)],
        children: [
          { path: '', loadComponent: () => import('./features/logframes/logframe-list/logframe-list.component').then((m) => m.LogframeListComponent), title: 'Log frames' },
          { path: 'new', loadComponent: () => import('./features/logframes/logframe-designer/logframe-designer.component').then((m) => m.LogframeDesignerComponent), title: 'Log frame designer' },
          { path: ':id', loadComponent: () => import('./features/logframes/logframe-designer/logframe-designer.component').then((m) => m.LogframeDesignerComponent), title: 'Log frame designer' },
        ],
      },
      { path: 'works', canActivate: [roleGuard(...TPME, ...NATIONAL, 'STATE_REVIEWER', 'DFO')], loadComponent: () => import('./features/works/works/works.component').then((m) => m.WorksComponent), title: 'CAMPA APO works' },
      { path: 'performance', canActivate: [roleGuard(...TPME, ...NATIONAL, 'STATE_REVIEWER', 'DFO')], loadComponent: () => import('./features/works/performance/performance.component').then((m) => m.PerformanceComponent), title: 'Inspector scores' },
      { path: 'kml-overlaps', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER', 'DFO')], loadComponent: () => import('./features/kml/kml-overlaps.component').then((m) => m.KmlOverlapsComponent), title: 'KML overlaps · CAMPA M&E' },
      { path: 'kml/:uuid', canActivate: [roleGuard(...TPME, ...NATIONAL, 'STATE_REVIEWER', 'DFO')], loadComponent: () => import('./features/kml/kml-page.component').then((m) => m.KmlPageComponent), title: 'KML boundary · CAMPA M&E' },
      { path: 'users', canActivate: [usersGuard], loadComponent: () => import('./features/users/users/users.component').then((m) => m.UsersComponent), title: 'Team & users' },
      { path: 'team', redirectTo: 'users' },
      { path: 'activities', loadComponent: () => import('./features/activities/activities/activities.component').then((m) => m.ActivitiesComponent), title: 'CAMPA activities' },
      { path: 'activity-master', canActivate: [roleGuard(...NATIONAL)], loadComponent: () => import('./features/activity-master/activity-master.component').then((m) => m.ActivityMasterComponent), title: 'Activity ↔ form mapping' },
      { path: 'apo/rules', canActivate: [roleGuard(...NATIONAL)], loadComponent: () => import('./features/apo/rule-builder/rule-builder.component').then((m) => m.RuleBuilderComponent), title: 'APO activity rules' },
      { path: 'apo/packages', canActivate: [roleGuard(...NATIONAL, 'STATE_REVIEWER')], loadComponent: () => import('./features/apo/package-generation/package-generation.component').then((m) => m.PackageGenerationComponent), title: 'APO package generation' },
      { path: 'analytics', loadComponent: () => import('./features/analytics/analytics.component').then((m) => m.AnalyticsComponent), title: 'Activity analytics' },
      { path: 'tracker', loadComponent: () => import('./features/analytics/work-tracker/work-tracker.component').then((m) => m.WorkTrackerComponent), title: 'Work completion tracker' },
      { path: 'forms', redirectTo: 'activities' },
      { path: 'forms/:id', redirectTo: 'activities' },
      { path: 'notifications', loadComponent: () => notif().then((m) => m.NotificationsComponent), title: 'Notifications' },
      { path: 'profile', loadComponent: () => profile().then((m) => m.ProfileComponent), title: 'Profile & settings' },
    ],
  },
  { path: '**', redirectTo: '' },
];
