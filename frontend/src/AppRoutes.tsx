import { Navigate, Route, Routes, useParams } from 'react-router'
import { isWeekStart, today, weekStart } from './dates'
import WeekPage from './week/WeekPage'

/**
 *   /                    this week
 *   /weeks/2026-12-07    that week (bookmarkable; Back works)
 *   /weeks/2026-12-09    corrected to its Monday
 *   anything else        home
 */
export default function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<Navigate to={`/weeks/${weekStart(today())}`} replace />} />
      <Route path="/weeks/:monday" element={<WeekRoute />} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

function WeekRoute() {
  const { monday = '' } = useParams()
  if (isWeekStart(monday)) {
    return <WeekPage monday={monday} />
  }
  // A real date that isn't a Monday goes to its week; anything else goes home.
  return <Navigate to={/^\d{4}-\d{2}-\d{2}$/.test(monday) ? `/weeks/${weekStart(monday)}` : '/'} replace />
}
