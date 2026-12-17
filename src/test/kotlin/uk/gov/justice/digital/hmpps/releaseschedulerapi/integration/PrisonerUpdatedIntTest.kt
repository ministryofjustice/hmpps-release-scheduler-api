package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PersonReference
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerUpdated
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerUpdatedInformation
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.prisonCode
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations.Companion.personSummary
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations.Companion.verifyAgainst
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchExtension.Companion.prisonerSearch
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchServer.Companion.prisoner
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PersonUpdatedHandler

class PrisonerUpdatedIntTest(
  @Autowired ps: PersonSummaryOperations,
  @Autowired private val personUpdateHandler: PersonUpdatedHandler,
  @Autowired ro: ReleaseOperations,
) : IntegrationTestBase(),
  PersonSummaryOperations by ps,
  ReleaseOperations by ro {

  @ParameterizedTest
  @ValueSource(strings = ["PERSONAL_DETAILS", "LOCATION", "STATUS"])
  fun `person detail is updated when event received`(change: String) {
    val prisonCode = prisonCode()
    val person = givenPersonSummary(personSummary())
    val newDetail = prisoner(prisonCode, person.identifier)
    prisonerSearch.givenPrisoners(prisonCode, setOf(person.identifier), listOf(newDetail))

    sendDomainEvent(prisonerUpdatedEvent(person.identifier, setOf(change)))

    waitUntil { (findPersonSummary(person.identifier)?.version ?: 0) > 0 }

    val updated = requireNotNull(findPersonSummary(person.identifier))
    updated.verifyAgainst(newDetail)
  }

  @Test
  fun `person temporarily out has responsible prison`() {
    val prisonCode = prisonCode()
    val person = givenPersonSummary(personSummary())
    val newDetail = prisoner(prisonCode, person.identifier, status = "ACTIVE OUT").copy(prisonId = "OUT")
    prisonerSearch.givenPrisoners(prisonCode, setOf(person.identifier), listOf(newDetail))

    sendDomainEvent(prisonerUpdatedEvent(person.identifier, setOf("LOCATION", "STATUS")))

    waitUntil { (findPersonSummary(person.identifier)?.version ?: 0) > 0 }

    val updated = requireNotNull(findPersonSummary(person.identifier))
    updated.verifyAgainst(newDetail)
    assertThat(updated.prisonCode).isEqualTo(prisonCode)
  }

  @Test
  fun `person released registered as OUT`() {
    val prisonCode = prisonCode()
    val person = givenPersonSummary(personSummary())
    val newDetail = prisoner(prisonCode, person.identifier, status = "INACTIVE OUT").copy(prisonId = "OUT")
    prisonerSearch.givenPrisoners(prisonCode, setOf(person.identifier), listOf(newDetail))

    sendDomainEvent(prisonerUpdatedEvent(person.identifier, setOf("LOCATION", "STATUS")))

    waitUntil { (findPersonSummary(person.identifier)?.version ?: 0) > 0 }

    val updated = requireNotNull(findPersonSummary(person.identifier))
    updated.verifyAgainst(newDetail)
    assertThat(updated.prisonCode).isEqualTo("OUT")
  }

  private fun prisonerUpdatedEvent(personIdentifier: String, changes: Set<String>): PrisonerUpdated = PrisonerUpdated(
    PrisonerUpdatedInformation(personIdentifier, changes),
    PersonReference.withIdentifier(personIdentifier),
  )

  @Test
  fun `prisoner updated event ignored if change not of interest`() {
    val prisonCode = prisonCode()
    val person = givenPersonSummary(personSummary())
    prisonerSearch.givenPrisoners(prisonCode, setOf(person.identifier))

    personUpdateHandler.handle(
      prisonerUpdatedEvent(
        person.identifier,
        setOf(
          "IDENTIFIERS",
          "ALERTS",
          "RESTRICTED_PATIENT",
          "SENTENCE",
          "INCENTIVE_LEVEL",
          "PHYSICAL_DETAILS",
          "CONTACT_DETAILS",
        ),
      ),
    )

    val unchanged = requireNotNull(findPersonSummary(person.identifier))
    assertThat(unchanged.version).isEqualTo(0)
    assertThat(unchanged.identifier).isEqualTo(person.identifier)
    assertThat(unchanged.firstName).isEqualTo(person.firstName)
    assertThat(unchanged.lastName).isEqualTo(person.lastName)
    assertThat(unchanged.prisonCode).isEqualTo(person.prisonCode)
  }
}
