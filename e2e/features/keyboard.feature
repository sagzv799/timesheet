Feature: Keyboard shortcuts
  The week screen can be used without the mouse.

  Background:
    Given a project Apollo with the task "Development"
    And I am signed in as a new member called Pat

  Scenario: Moving between weeks
    When I press the "]" key
    Then I am on the week after the week of today
    When I press the "t" key
    Then I am on the week of today

  Scenario: The shortcut list
    When I press the "?" key
    Then I see the heading "Keyboard shortcuts"
    When I press the "Escape" key
    Then I don't see the heading "Keyboard shortcuts"

  Scenario: Jumping to quick add and opening a cell from the keyboard
    Given I have logged "1h" to "Apollo/Development" today
    When I press the "/" key
    Then quick add has the focus
    When I move to the "Apollo/Development" cell for today and press Enter
    Then the panel lists "1h" with the note "No note"
    When I press the "Escape" key
    Then the panel is closed
