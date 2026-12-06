# Using the timesheet

A short guide for anyone new to the app. The first part is for everyone; the second is for admins.

The screenshots come from the local version (`docker compose up`), signed in as the sample people:
Alice (a member) and Dana (an admin).

- [Signing in](#signing-in)
- [Your week](#your-week)
- [Logging time](#logging-time): quick add, the grid, the timer
- [Changing or deleting time](#changing-or-deleting-time)
- [Submitting your week](#submitting-your-week)
- [Keyboard shortcuts](#keyboard-shortcuts)
- [For admins](#for-admins): the overview, reopening a week, exporting, closing the books, people, projects
- [Why can't I…?](#why-cant-i)

---

## Signing in

Open the app and you're sent to the company sign-in page. Sign in with your work account and you land
on this week.

![The sign-in page](guide/01-sign-in.png)

You only need to sign in once a day: you stay signed in while you use it, and after 8 hours without
using it you're asked again. **Sign out** is top right.

> Locally this page is Keycloak (try `alice` / `alice`). In the real app it's the company's sign-in page,
> and you're added by an admin; there's no sign-up.

## Your week

![The week view](guide/02-week.png)

- **A row per project and task, a column per day.** Each cell is the time on that task that day; the
  right-hand column and the bottom row are the totals. Today's column is shaded.
- **Under the grid**, the week's time by project (non-billable projects are marked).
- **Open** or **Submitted** under the title says where the week stands.
- **Previous** and **Next** move between weeks. Every week has its own address
  (`/weeks/2026-11-30`), so you can bookmark one, and the browser's Back button works.

Time is shown in hours and minutes, with the units spelled out: `7h 30m` is seven and a half hours,
`8h` is eight, and `45m` is three quarters of an hour.

## Logging time

There are three ways to log time. Use whichever suits the moment.

### 1. Quick add: type a line, press Enter

The fastest way, once you're used to it. Type in the box at the top:

```
acme/dev 1.5 fixed login bug
```

That's the **project**, a slash, the **task**, the **time**, and an optional **note**. It's logged on
today. To log on another day of the week, start with the day: `tue acme/des 2 wireframes`.

![Logging two entries with quick add](guide/quick-add.gif)

- You only need the **first few letters** of the project and task. Suggestions appear as you type:
  **↑ ↓** to choose, **Tab** to complete. If what you typed could mean two things, it says so rather
  than guessing.
- Before you press Enter, the line under the box tells you exactly what will be logged.
- The box stays ready for the next line, so you can log a whole day in a few seconds.

![Quick add suggesting a task](guide/03-quick-add-suggestions.png)

**Writing the time.** Any of these work: `1.5`, `1:30`, `90m`, `1h30m`, `2h`. A plain number is hours
(`8` is 8 hours). Time is rounded **up** to the next 15 minutes, so 20 minutes is logged as 30m.

### 2. The grid: click a cell

Click any cell (or press **Add time**) to open the panel on the right. It lists what's already in that
cell and has a form to add more, already filled in with that project, task and day: type the time and
press **Add**.

![The panel for a cell, with its entry and the form to add more](guide/04-entry-panel.png)

### 3. The timer: start it, get on with your work

For calls, debugging sessions, anything where you don't want to watch the clock. Press **▶ Start timer**
at the top (or just press **`s`**), pick the project and task, add a note if you like, and press
**Start**. It remembers what you timed last.

![Starting the timer](guide/06-timer-start.png)

The header shows what's running and for how long, on every page. Press **■ Stop** (or `s` again) and the
time is logged, rounded up to 15 minutes, on the day you started.

![Starting and stopping the timer](guide/timer.gif)

- The timer lives on the server: closing the tab, reloading, or opening the app on another computer
  doesn't lose it.
- **Forgot to stop it?** If it ran for more than 24 hours, Stop asks how much time to log instead.
- **Discard…** throws the time away (it asks first).

## Changing or deleting time

Click the cell. The panel lists each entry with **Edit** and **Delete**. Edit lets you change anything:
the time, the note, even the day or task. Delete asks once more before it removes the entry.

If someone else changed the same entry since you opened it (an admin fixing it, say, or you in another
tab), the app says so and shows the newer version instead of overwriting it.

## Submitting your week

When the week is done, press **Submit week…**. It shows the total and warns you about any weekday with
nothing logged, the most common mistake.

![The submit confirmation, warning about empty days](guide/07-submit-confirm.png)

Once submitted, the week is read-only. If you spot a mistake afterwards, ask an admin to reopen it.

## Keyboard shortcuts

You can use the whole app without the mouse. Press **`?`** any time for the list.

| Key | Does |
|---|---|
| `/` or `n` | Jump to quick add |
| `[` and `]` | Previous and next week |
| `t` | This week |
| `s` | Start or stop the timer |
| Arrow keys | Move around the grid |
| `Enter` | Open the cell |
| `Esc` | Close the panel, the timer form or the list |

![Moving around the grid with the keyboard, opening a cell, changing week, and the shortcut list](guide/keyboard.gif)

Shortcuts never fire while you're typing in a box, so you can't trigger one by accident in a note.

---

## For admins

Admins see **Admin** in the header. It has four sections: **Overview**, **People**, **Projects** and
**Close books**.

### The overview: who's logged what, and who's missing

![The admin overview for a month](guide/08-admin-overview.png)

Everyone's time for a period, a row per person and a column per week. It starts on this month; use
**Last month**, or pick any dates (up to six months) and press **Show**.

- **Submitted** weeks are marked in teal.
- **Missing** (red) means the week is over and still hasn't been submitted: that's who to chase. It
  isn't shown for people who have left, or for weeks before someone first signed in.
- The summary line counts the missing timesheets for the period.
- **Click any cell** to open that person's week.

### Opening someone's week, and reopening it

From the overview you see the person's week exactly as they do, but read-only. If it's submitted and
needs fixing, write a reason under **Reopen for changes** and press **Reopen week**. They can then change
it and submit again. The reason is kept in the audit trail.

![Someone's submitted week, with the form to reopen it](guide/09-person-week-reopen.png)

### Exporting to a spreadsheet

**Export CSV** on the overview downloads the period you're looking at: one row per week, person and
project, with hours, whether it's billable, and whether the week was submitted. It opens cleanly in
Excel and Google Sheets, ready for a pivot table.

### Closing the books

When a period has been invoiced, close it so nobody can change it afterwards: pick the last day (today
at the latest), add a reason if you like, and press **Close through…**.

![Closing the books through the end of November](guide/10-close-books.png)

From then on, nobody can add, change or delete time on or before that day, admins included. You can
move the date back or clear it if you have to; the page shows who set it and when, and every change
goes in the audit trail.

### People

Everyone appears here after their first sign-in. You can make someone an admin or a member, and
deactivate someone who has left. Each change asks first and **takes effect immediately**: the person is
signed out, and the next time they come back they get their new access (or, if deactivated, can't sign
in). Their logged time is always kept.

![The people page, confirming a deactivation](guide/11-people.png)

You can't change your own account, so there's always at least one admin left.

### Projects and tasks

Press **New project** and fill in the form. Each field has a short tip under it:

- **Code**: a short, unique tag like `ACME`, which people type when logging time (`acme/dev 1.5`). 2 to
  20 letters, digits or dashes. It **can't be changed later**, so pick it with care.
- **Name**: what the work is, like "Website rebuild". People see it next to the code when they pick a
  project.
- **Client**: who the work is for, like "Acme Corp". For internal work, use the firm's own name. It's a
  column in the CSV export.
- **Billable**: untick it for time the client isn't charged for, like internal work or training.

![The projects page, with the form for a new project](guide/12-projects.png)

Then add the project's tasks in its card below. **Edit** changes the name, client or billable later.
**Archive** a project or task when work on it ends: nobody can log new time on it, but time already
logged stays as it is. Archived ones can be shown and unarchived.

---

## Why can't I…?

**…change time on a day?** The day is shaded in the grid, and hovering over it tells you why. Either
your week is submitted (ask an admin to reopen it), or the books are closed for that period (ask
whoever closed them).

**…log more time on a day?** A day can hold at most 24 hours in total, across all your entries.

**…find a project?** It may be archived, or not created yet. Ask an admin.

**…see a colleague's week?** Only admins can see other people's time.

**…sign in?** If you've left the company or been deactivated, sign-in is refused with an explanation.
Otherwise, ask an admin to check you've been added.
