Feature: Submitting a week, and an admin reopening it
  A submitted week is read-only. If something needs fixing, an admin reopens it with a reason.

  Background:
    Given a project Apollo with the task "Development"
    And I am signed in as a new member called Pat
    And I have logged "7h 30m" to "Apollo/Development" today

  Scenario: The confirmation shows the total before submitting
    When I start submitting the week
    Then the confirmation says "Submit 7h 30m"
    And the confirmation says "Once submitted, only an admin can reopen it."
    When I press "Cancel"
    Then the week is "Open"

  Scenario: A submitted week can't be changed
    When I submit the week
    Then the week is "Submitted"
    And I can't change any time this week

  Scenario: An admin reopens a submitted week and the member can change it again
    Given I submit the week
    When Dana signs in
    And I open Pat's week of today from the overview
    Then the week is "Submitted"
    When I reopen the week because "Wrong project on Tuesday"
    Then the week is "Open"
    When I switch back to Pat
    And I reload the page
    Then the week is "Open"
    And I see "Reopened by an admin"
    And I can change time this week
