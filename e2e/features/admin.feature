Feature: Admin
  What admins need: everyone's time at a glance, the CSV for billing, projects, people, and closing
  the books once a period has been invoiced.

  Scenario: The overview shows each person's week and whether it's submitted
    Given a project Apollo with the task "Development"
    And I am signed in as a new member called Pat
    And I have logged "6h" to "Apollo/Development" today
    And I submit the week
    When Dana signs in
    And I look at the overview for the week of today
    Then the overview shows Pat with "6h" for the week of today, Submitted
    And the export link covers the week of today

  Scenario: The CSV export has a line per person, week and project
    Given a project Apollo with the task "Development"
    And I am signed in as a new member called Pat
    And I have logged "2h 30m" to "Apollo/Development" today
    When Dana signs in
    And I look at the overview for the week of today
    And I download the CSV export
    Then the CSV has a line for Pat on Apollo with "2.50" hours

  Scenario: Creating a project with tasks, then logging time on it
    Given Pat is a new member
    And I am signed in as Dana
    When I go to "/admin/projects"
    And I create the project Hermes for the client "Hermes Ltd"
    And I add the task "Research" to Hermes
    And I add the task "Writing" to Hermes
    Then the project Hermes is listed with the tasks "Research, Writing"
    When Pat signs in
    And I quick add "hermes/wri 2 first draft"
    Then "Hermes/Writing" shows "2h" today

  Scenario: An archived project can't take new time
    Given a project Apollo with the task "Development"
    And I am signed in as Dana
    When I go to "/admin/projects"
    And I archive the project Apollo
    Then I don't see "Apollo"
    Given I am signed in as a new member called Pat
    When I quick add "apollo/dev 1"
    Then the grid says "No time logged this week yet."

  Scenario: Making someone an admin takes effect when they next load the app
    Given I am signed in as a new member called Pat
    And there is no "Admin" link
    When Dana signs in
    And I go to "/admin/people"
    And I make Pat an admin
    Then Pat is listed as "Admin" and "Active"
    When I switch back to Pat
    And I reload the page
    Then there is a "Admin" link

  Scenario: A deactivated person is signed out and can't come back
    Given I am signed in as a new member called Pat
    When Dana signs in
    And I go to "/admin/people"
    And I deactivate Pat
    Then Pat is listed as "Member" and "Deactivated"
    When I switch back to Pat
    And I reload the page
    Then I see the error "Your account has been deactivated."

  Scenario: Closing the books stops changes on and before the date
    Given I am signed in as Dana
    When I go to "/admin/lock"
    And I close the books through 2001-01-07 because "2000 invoiced"
    Then I see "Books closed through"
    Given I am signed in as a new member called Pat
    When I go to the week of 2001-01-01
    Then I see "Books closed through Sun 7 Jan"
    And I can't change any time this week
