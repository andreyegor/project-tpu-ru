import { createBrowserRouter, Navigate, Outlet } from 'react-router-dom'
import { MainLayout, SettingsLayout } from '../layouts'
import { LoginPage } from '@/pages/login'
import { NotFoundPage } from '@/pages/not-found'
import { MainPage } from '@/pages/main/'
import { ProjectsPage } from '@/pages/projects'
import { ProjectPage } from '@/pages/project'
import { ProposalsPage } from '@/pages/proposals'
import { UsersPage } from '@/pages/users'
import { RolesPage } from '@/pages/roles'
import { ReportsPage } from '@/pages/reports'
import { UserPage } from '@/pages/user'
import { TagsSettingsPage } from '@/pages/tags-settings'
import { PartnersSettingsPage } from '@/pages/parnters-settings'
import { CheckpointsSettingsPage } from '@/pages/checkpoints-settings'
import { PlatformsSettingsPage } from '@/pages/platforms-settings'
import { ComplaintsSettingsPage } from '@/pages/complaints-settings'
import { AuthBootstrapper } from '@/features/auth'
import { CapabilityGuard, ProtectedRoute } from '@/features/protected-route'
import {
  USER_CAPABILITIES,
  getFirstAllowedSettingsRoute,
  useMe
} from '@/entities/user'
import { Card, ROUTES } from '@/shared'

const RootRoute = () => {
  return (
    <>
      <AuthBootstrapper />
      <Outlet />
    </>
  )
}

const SettingsIndexRedirect = () => {
  const me = useMe()
  const target = getFirstAllowedSettingsRoute(me.data)
  if (!target) {
    return (
      <Card title='Недостаточно прав'>
        <p>У вашей учётной записи нет доступа к разделам настроек.</p>
      </Card>
    )
  }
  return <Navigate to={target} replace />
}

export const router = createBrowserRouter([
  {
    element: <RootRoute />,
    children: [
      { path: ROUTES.LOGIN, element: <LoginPage /> },
      {
        element: <ProtectedRoute />,
        children: [
          {
            element: <MainLayout />,
            children: [
              { index: true, element: <MainPage /> },
              { path: ROUTES.PROJECTS, element: <ProjectsPage /> },
              { path: ROUTES.PROJECT, element: <ProjectPage /> },
              {
                path: ROUTES.PROPOSALS,
                element: (
                  <CapabilityGuard required={[USER_CAPABILITIES.CanReviewProjects]}>
                    <ProposalsPage />
                  </CapabilityGuard>
                )
              },
              { path: ROUTES.USERS, element: <UsersPage /> },
              { path: ROUTES.USER, element: <UserPage /> },
              {
                path: ROUTES.ROLES,
                element: (
                  <CapabilityGuard
                    required={[
                      USER_CAPABILITIES.CanManageProjectRoleTypes,
                      USER_CAPABILITIES.CanEditSkills
                    ]}
                  >
                    <RolesPage />
                  </CapabilityGuard>
                )
              },
              { path: ROUTES.REPORTS, element: <ReportsPage /> },
              {
                path: ROUTES.SETTINGS.BASE,
                element: <SettingsLayout />,
                children: [
                  { index: true, element: <SettingsIndexRedirect /> },
                  {
                    path: 'tags',
                    element: (
                      <CapabilityGuard required={[USER_CAPABILITIES.CanEditTags]}>
                        <TagsSettingsPage />
                      </CapabilityGuard>
                    )
                  },
                  {
                    path: 'partners',
                    element: (
                      <CapabilityGuard required={[USER_CAPABILITIES.CanManagePartners]}>
                        <PartnersSettingsPage />
                      </CapabilityGuard>
                    )
                  },
                  {
                    path: 'checkpoints',
                    element: (
                      <CapabilityGuard required={[USER_CAPABILITIES.CanEditCheckpoints]}>
                        <CheckpointsSettingsPage />
                      </CapabilityGuard>
                    )
                  },
                  {
                    path: 'platforms',
                    element: (
                      <CapabilityGuard required={[USER_CAPABILITIES.CanEditPlatforms]}>
                        <PlatformsSettingsPage />
                      </CapabilityGuard>
                    )
                  },
                  {
                    path: 'complaints',
                    element: (
                      <CapabilityGuard required={[USER_CAPABILITIES.CanManageUserComplaints]}>
                        <ComplaintsSettingsPage />
                      </CapabilityGuard>
                    )
                  },
                  { path: 'project-roles', element: <Navigate to={ROUTES.ROLES} replace /> }
                ]
              }
            ]
          }
        ]
      },
      { path: '*', element: <NotFoundPage /> }
    ]
  }
])
