Feature: Signing in
  People sign in with their work account. Anyone outside the firm is turned away with a reason,
  and signing out says so instead of bouncing straight back to the sign-in page.

  Scenario: A new member signs in for the first time and lands on this week
    Given Pat is a new member
    When Pat signs in
    Then the header shows Pat is signed in
    And I am on the week of today
    And there is no "Admin" link

  Scenario: An admin sees the admin area
    When Dana signs in
    Then the header shows Dana is signed in
    And there is a "Admin" link

  Scenario: Someone outside the firm is refused
    When Eve tries to sign in
    Then I see the error "That account isn't part of this company"
    And there is a "Sign in" button

  Scenario: Signing out
    Given I am signed in as a new member called Pat
    When I sign out
    Then I see the message "You've signed out."
    And there is a "Sign in" button
