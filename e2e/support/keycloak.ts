/**
 * Throwaway sign-in accounts, made through Keycloak's admin API for one scenario and deleted after it.
 * Each scenario gets people nobody else uses, so it starts from an empty timesheet and can't trip over
 * another scenario, a previous run, or the sample data.
 */

const KEYCLOAK_URL = process.env.KEYCLOAK_URL ?? 'http://localhost:8081'
const REALM = 'timesheet'
// The local container's bootstrap admin (docker-compose.yml). Never a real credential.
const ADMIN_USER = process.env.KEYCLOAK_ADMIN_USER ?? 'admin'
const ADMIN_PASSWORD = process.env.KEYCLOAK_ADMIN_PASSWORD ?? 'admin'

export interface Account {
  keycloakId: string
  username: string
  password: string
  email: string
  firstName: string
  lastName: string
  /** What the app shows: the token's `name` claim. */
  fullName: string
}

async function adminToken(): Promise<string> {
  const response = await fetch(`${KEYCLOAK_URL}/realms/master/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'password', client_id: 'admin-cli', username: ADMIN_USER, password: ADMIN_PASSWORD,
    }),
  })
  if (!response.ok) throw new Error(`Keycloak admin sign-in failed: ${response.status} ${await response.text()}`)
  return ((await response.json()) as { access_token: string }).access_token
}

/** A new person at the firm (an @firm.test address, so the app lets them in). */
export async function createAccount(firstName: string, runId: string): Promise<Account> {
  const username = `${firstName.toLowerCase()}-${runId.toLowerCase()}`
  const lastName = `Tester-${runId}`
  const account = {
    username,
    password: `pw-${runId}`,
    email: `${username}@firm.test`,
    firstName,
    lastName,
    fullName: `${firstName} ${lastName}`,
  }
  const token = await adminToken()
  const response = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username, email: account.email, firstName, lastName, enabled: true, emailVerified: true,
      credentials: [{ type: 'password', value: account.password, temporary: false }],
    }),
  })
  if (response.status !== 201) {
    throw new Error(`Couldn't create Keycloak user ${username}: ${response.status} ${await response.text()}`)
  }
  const keycloakId = response.headers.get('location')?.split('/').pop() ?? ''
  return { keycloakId, ...account }
}

export async function deleteAccount(account: Account): Promise<void> {
  const token = await adminToken()
  await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users/${account.keycloakId}`, {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${token}` },
  })
}
