import { lazy, Suspense, type ReactNode } from 'react'
import { createBrowserRouter, Navigate } from 'react-router-dom'
import { RootRoute } from './RootRoute'
import { RouteErrorBoundary } from './RouteErrorBoundary'
import { ProtectedRoute } from './ProtectedRoute'
import { RoleRoute } from './RoleRoute'
import { MainLayout } from '@/pages/main-layout'
import { CatalogLayout, Catalog } from '@/pages/catalog-layout'
import { LoginPage } from '@/pages/login-page'
import { ROUTES } from '@/shared/config'

const ProjectPage = lazy(() => import('@/pages/catalog-layout').then((m) => ({ default: m.ProjectPage })))
const MyPlatformPage = lazy(() => import('@/pages/my-platform').then((m) => ({ default: m.MyPlatformPage })))
const ProjectActivitiesLayout = lazy(() => import('@/pages/my-platform').then((m) => ({ default: m.ProjectActivitiesLayout })))
const MyProfile = lazy(() => import('@/pages/my-profile').then((m) => ({ default: m.MyProfile })))
const CreateProjectPage = lazy(() => import('@/pages/create-project').then((m) => ({ default: m.CreateProjectPage })))
const NotFoundPage = lazy(() => import('@/pages/not-found-page').then((m) => ({ default: m.NotFoundPage })))
const SomeoneProfile = lazy(() => import('@/pages/someone-profile').then((m) => ({ default: m.SomeoneProfile })))
const NotificationsPage = lazy(() => import('@/pages/notifications-page').then((m) => ({ default: m.NotificationsPage })))

const withSuspense = (element: ReactNode) => <Suspense fallback={null}>{element}</Suspense>

export const router = createBrowserRouter([
  {
    element: <RootRoute />,
    errorElement: <RouteErrorBoundary />,
    children: [
      {
        path: ROUTES.LOGIN,
        element: <LoginPage />
      },
      {
        path: ROUTES.MAIN,
        element: <MainLayout />,
        children: [
          {
            element: <ProtectedRoute />,
            children: [
              {
                index: true,
                element: withSuspense(<MyPlatformPage />)
              },
              {
                path: ROUTES.ACTIVITY.BASE,
                element: withSuspense(<ProjectActivitiesLayout />)
              },
              {
                path: ROUTES.MANAGE.BASE,
                element: (
                  <RoleRoute roles={["Curator", "Mentor"]} />
                ),
                children: [
                  {
                    index: true,
                    element: withSuspense(<ProjectActivitiesLayout />)
                  }
                ]
              },
              {
                path: ROUTES.MODERATION.BASE,
                element: (
                  <RoleRoute roles={["Moderator"]} />
                ),
                children: [
                  {
                    index: true,
                    element: withSuspense(<ProjectActivitiesLayout />)
                  }
                ]
              },
              {
                path: ROUTES.PROJECTS.CREATE,
                element: withSuspense(<CreateProjectPage />)
              },
              {
                path: ROUTES.PROFILE.BASE,
                element: withSuspense(<MyProfile />)
              },
              {
                path: ROUTES.NOTIFICATION.BASE,
                element: withSuspense(<NotificationsPage />)
              }
            ]
          },
          {
            path: ROUTES.PROJECTS.BASE,
            element: <CatalogLayout />,
            children: [
              {
                index: true,
                element: <Navigate to={ROUTES.PROJECTS.RECRUITMENT} replace />
              },
              {
                path: ROUTES.PROJECTS.RECRUITMENT,
                element: <Catalog />
              },
              {
                path: ROUTES.PROJECTS.IN_PROGRESS,
                element: <Catalog />
              },
              {
                path: ROUTES.PROJECTS.PROJECT,
                element: withSuspense(<ProjectPage />)
              }
            ]
          },
          {
            path: ROUTES.PROFILE.BY_ID,
            element: withSuspense(<SomeoneProfile />)
          }
        ]
      },
      {
        path: '*',
        element: withSuspense(<NotFoundPage />)
      }
    ]
  }
])
