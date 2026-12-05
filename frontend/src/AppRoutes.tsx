import { Navigate, Route, Routes, useParams } from 'react-router'
import LockPage from './admin/LockPage'
import OverviewPage from './admin/OverviewPage'
import PeoplePage from './admin/PeoplePage'
import PersonWeekPage from './admin/PersonWeekPage'
import ProjectsPage from './admin/ProjectsPage'
import type { Me } from './auth/session'
import { isWeekStart, today, weekStart } from './dates'
import WeekPage from './week/WeekPage'

/**
 *   /                                   this week
 *   /weeks/2026-12-07                   that week (bookmarkable; Back works)
 *   /weeks/2026-12-09                   corrected to its Monday
 *   /admin?from=…&to=…                  admins: everyone's time for a period
 *   /admin/people/3/weeks/2026-12-07    admins: someone's week, read-only, with Reopen
 *   /admin/people, /admin/projects, /admin/lock
 *   anything else                       home (and members asking for /admin go home too)
 */
export default function AppRoutes({ me }: { me?: Me }) {
  return (
    <Routes>
      <Route path="/" element={<Navigate to={`/weeks/${weekStart(today())}`} replace />} />
      <Route path="/weeks/:monday" element={<WeekRoute />} />
      {me?.admin && (
        <>
          <Route path="/admin" element={<OverviewPage />} />
          <Route path="/admin/people" element={<PeoplePage myId={me.id} />} />
          <Route path="/admin/projects" element={<ProjectsPage />} />
          <Route path="/admin/lock" element={<LockPage />} />
          <Route path="/admin/people/:userId/weeks/:monday" element={<PersonWeekRoute />} />
        </>
      )}
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

function WeekRoute() {
  const { monday = '' } = useParams()
  if (isWeekStart(monday)) {
    return <WeekPage monday={monday} />
  }
  return <Navigate to={toMonday(monday, '/weeks/', '/')} replace />
}

function PersonWeekRoute() {
  const { userId = '', monday = '' } = useParams()
  if (!/^\d+$/.test(userId)) return <Navigate to="/admin" replace />
  if (isWeekStart(monday)) {
    return <PersonWeekPage key={`${userId}/${monday}`} userId={Number(userId)} monday={monday} />
  }
  return <Navigate to={toMonday(monday, `/admin/people/${userId}/weeks/`, '/admin')} replace />
}

/** A real date that isn't a Monday goes to its week; anything else goes to `fallback`. */
function toMonday(date: string, prefix: string, fallback: string) {
  return /^\d{4}-\d{2}-\d{2}$/.test(date) ? `${prefix}${weekStart(date)}` : fallback
}
