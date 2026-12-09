Feature: The timer
  Start it, get on with the work, stop it and the time is logged, rounded up to 15 minutes, on the
  day it started. It lives on the server, so a reload doesn't lose it.

  Background:
    Given a project Apollo with the tasks "Development, Meetings"
    And I am signed in as a new member called Pat

  Scenario: Starting and stopping the timer logs the time
    When I start the timer on "Apollo/Meetings" with the note "client call"
    Then the timer is running for "Apollo/Meetings"
    When I stop the timer
    Then I see the message "Logged 15m"
    And no timer is running
    And "Apollo/Meetings" shows "15m" today

  Scenario: The timer survives a reload
    When I start the timer on "Apollo/Development"
    And I reload the page
    Then the timer is running for "Apollo/Development"

  Scenario: Discarding the timer logs nothing
    When I start the timer on "Apollo/Development"
    And I discard the timer
    Then no timer is running
    And the grid says "No time logged this week yet."

  Scenario: The s key starts the timer
    When I press the "s" key
    Then I see the "Start a timer" dialog
