package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PersonReference
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerMerged
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerMergedInformation
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.personIdentifier
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperationsImpl.Companion.release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchExtension.Companion.prisonerSearch
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchServer.Companion.prisoner

class PrisonerMergedIntTest(
  @Autowired ps: PersonSummaryOperations,
  @Autowired ro: ReleaseOperations,
) : IntegrationTestBase(),
  PersonSummaryOperations by ps,
  ReleaseOperations by ro {

  @Test
  fun `new person created and existing records moved`() {
    val existing = givenRelease(release())
    val personIdentifier = personIdentifier()
    prisonerSearch.givenPrisoner(prisoner(existing.person.prisonCode, personIdentifier))

    sendDomainEvent(prisonerMergedEvent(existing.person.identifier, personIdentifier))

    waitUntil { (findRelease(existing.id)?.version ?: 0) > 0 }

    val updated = requireNotNull(findRelease(existing.id))
    assertThat(updated.person.identifier).isEqualTo(personIdentifier)

    assertThat(findPersonSummary(existing.person.identifier)).isNull()
  }

  @Test
  fun `both sets of records merged`() {
    val fromIdentifier = personIdentifier()
    val toIdentifier = personIdentifier()

    val r1 = givenRelease(release(fromIdentifier))
    val r2 = givenRelease(release(toIdentifier))

    sendDomainEvent(prisonerMergedEvent(fromIdentifier, toIdentifier))

    waitUntil { (findRelease(r1.id)?.version ?: 0) > 0 }

    val updated = requireNotNull(findRelease(r1.id))
    assertThat(updated.person.identifier).isEqualTo(toIdentifier)

    val noChange = requireNotNull(findRelease(r2.id))
    assertThat(noChange.person.identifier).isEqualTo(toIdentifier)
    assertThat(noChange.version).isEqualTo(0)

    assertThat(findPersonSummary(fromIdentifier)).isNull()
  }

  private fun prisonerMergedEvent(from: String, to: String): PrisonerMerged = PrisonerMerged(
    PrisonerMergedInformation(from, to),
    PersonReference.withIdentifier(to),
  )
}
