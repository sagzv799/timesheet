Feature: Logging time
  The three everyday ways in: a line of quick add, the panel behind a grid cell, and changing or
  deleting what's there. The grid and its totals always show what the server saved.

  Background:
    Given a project Apollo with the tasks "Development, Design"
    And I am signed in as a new member called Pat

  Scenario: Quick add logs a line on today and stays ready for the next one
    When I quick add "apollo/dev 1.5 fixed login bug"
    Then I see the message "Logged 1h 30m"
    And quick add is empty
    And quick add has the focus
    And "Apollo/Development" shows "1h 30m" today
    And the week total is "1h 30m"

  Scenario: Quick add suggests tasks and previews the entry before saving
    When I type "apollo/de" into quick add
    Then quick add suggests "apollo/development"
    And quick add suggests "apollo/design"
    When I press the "Escape" key
    And I type "s 45m wireframes" into quick add
    Then quick add says it will log "45m"
    And quick add says it will log "Apollo · Design"

  Scenario Outline: Quick add reads time written in different ways
    When I quick add "apollo/dev <written>"
    Then "Apollo/Development" shows "<logged>" today

    Examples:
      | written | logged |
      | 1.5     | 1h 30m |
      | 1:30    | 1h 30m |
      | 90m     | 1h 30m |
      | 2h      | 2h     |
      | 20m     | 30m    |

  Scenario: Quick add explains a line it can't read
    When I quick add "zzz/dev 1"
    Then I see the error "zzz"
    And the grid says "No time logged this week yet."

  Scenario: Adding time from a grid cell's panel
    Given I have logged "1h" to "Apollo/Development" today
    When I open the "Apollo/Development" cell for today
    Then the panel lists "1h" with the note "No note"
    When I add "30m" with the note "code review" in the panel
    Then the panel is closed
    And "Apollo/Development" shows "1h 30m" today

  Scenario: Changing an entry
    Given I have logged "1h" to "Apollo/Development" today
    When I open the "Apollo/Development" cell for today
    And I change the "1h" entry to "2:15"
    Then "Apollo/Development" shows "2h 15m" today
    And the totals by project show Apollo at "2h 15m"

  Scenario: Deleting an entry asks once more
    Given I have logged "1h" to "Apollo/Development" today
    When I open the "Apollo/Development" cell for today
    And I delete the "1h" entry
    Then the grid says "No time logged this week yet."
    And the week total is "0h"
