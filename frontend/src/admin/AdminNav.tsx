import { NavLink } from 'react-router'

/** The admin area's sections. */
export default function AdminNav() {
  return (
    <nav aria-label="Admin" className="admin-nav">
      <NavLink to="/admin" end>Overview</NavLink>
      <NavLink to="/admin/people" end>People</NavLink>
      <NavLink to="/admin/projects">Projects</NavLink>
      <NavLink to="/admin/lock">Close books</NavLink>
    </nav>
  )
}
