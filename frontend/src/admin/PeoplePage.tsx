import { useState } from 'react'
import { useChangePerson, usePeople, type Person, type PersonChange } from '../api/admin'
import AdminNav from './AdminNav'
import ErrorNotice from './ErrorNotice'
import { usePageTitle } from '../usePageTitle'
import './admin.css'

/**
 * Who can use the app. People appear here after their first sign-in. Changes take effect at once: the
 * person is signed out and gets the new role (or is refused) when they come back. You can't change
 * yourself, so there's always an admin left.
 */
export default function PeoplePage({ myId }: { myId: number }) {
  const people = usePeople()
  usePageTitle('People', 'Admin')
  const change = useChangePerson()
  const [confirming, setConfirming] = useState<{ person: Person; change: PersonChange; text: string } | null>(null)

  const ask = (person: Person, c: PersonChange, text: string) => {
    change.reset()
    setConfirming({ person, change: c, text })
  }

  return (
    <section aria-labelledby="people-title" className="admin">
      <AdminNav />
      <header className="admin-header">
        <h1 id="people-title">People</h1>
      </header>
      <p className="muted">People are added the first time they sign in. Nobody is deleted: their time still counts.</p>
      {people.isPending && <p role="status">Loading…</p>}
      <ErrorNotice error={people.error} fallback="Couldn't load people." />
      <ErrorNotice error={change.error} />
      {confirming && (
        <div role="alertdialog" aria-labelledby="confirm-text" className="admin-card confirm">
          <p id="confirm-text">{confirming.text} They'll be signed out now.</p>
          <div className="form-actions">
            <button
              type="button"
              className={'active' in confirming.change && !confirming.change.active ? 'danger' : 'primary'}
              disabled={change.isPending}
              onClick={() => change.mutate(confirming.change, { onSuccess: () => setConfirming(null) })}
            >
              {change.isPending ? 'Saving…' : 'Confirm'}
            </button>
            <button type="button" onClick={() => setConfirming(null)}>Cancel</button>
          </div>
        </div>
      )}
      {people.data && (
        <div className="table-scroll">
        <table className="admin-table">
          <thead>
            <tr><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Role</th><th scope="col">Status</th><th scope="col"><span className="visually-hidden">Actions</span></th></tr>
          </thead>
          <tbody>
            {people.data.map((p) => {
              const me = p.id === myId
              return (
                <tr key={p.id} className={p.active ? undefined : 'inactive'}>
                  <th scope="row">{p.name}{me && <span className="muted"> (you)</span>}</th>
                  <td>{p.email}</td>
                  <td>{p.role === 'ADMIN' ? 'Admin' : 'Member'}</td>
                  <td>{p.active ? 'Active' : 'Deactivated'}</td>
                  <td className="row-actions">
                    {me ? (
                      <span className="muted">Another admin can change your account</span>
                    ) : (
                      <>
                        <button type="button" disabled={!p.active}
                          onClick={() => p.role === 'ADMIN'
                            ? ask(p, { id: p.id, role: 'MEMBER' }, `Make ${p.name} a member? They'll lose admin access.`)
                            : ask(p, { id: p.id, role: 'ADMIN' }, `Make ${p.name} an admin? They'll see everyone's time and can change settings.`)}>
                          {p.role === 'ADMIN' ? 'Make member' : 'Make admin'}
                        </button>
                        {p.active ? (
                          <button type="button" onClick={() => ask(p, { id: p.id, active: false }, `Deactivate ${p.name}? They won't be able to sign in; their time is kept.`)}>
                            Deactivate
                          </button>
                        ) : (
                          <button type="button" onClick={() => ask(p, { id: p.id, active: true }, `Reactivate ${p.name}? They'll be able to sign in again.`)}>
                            Reactivate
                          </button>
                        )}
                      </>
                    )}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
        </div>
      )}
    </section>
  )
}
