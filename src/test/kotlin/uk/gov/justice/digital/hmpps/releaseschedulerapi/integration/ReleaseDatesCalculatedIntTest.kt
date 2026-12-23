package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.beans.factory.annotation.Autowired
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.ApprovedReleaseDate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.ApprovedReleaseType
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.AutoReleaseDate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.AutoReleaseType
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.GroupedReleaseDates
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.CalculatedReleaseDatesChanged
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PersonReference
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.ReleaseDatesChangedInformation
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.personIdentifier
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.prisonCode
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations.Companion.verifyAgainst
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperationsImpl.Companion.release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.CalculateReleaseDatesExtension.Companion.crdMockServer
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.CalculateReleaseDatesMockServer.Companion.releaseDate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchExtension.Companion.prisonerSearch
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchServer.Companion.prisoner
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.MergeCalculatedReleaseDates
import java.time.LocalDate

class ReleaseDatesCalculatedIntTest(
  @Autowired ps: PersonSummaryOperations,
  @Autowired ro: ReleaseOperations,
  @Autowired private val merge: MergeCalculatedReleaseDates,
) : IntegrationTestBase(),
  PersonSummaryOperations by ps,
  ReleaseOperations by ro {

  @Test
  fun `ignores prisoner not found after event`() {
    // caused by merged prisoners causing a calculation changed event
    val personIdentifier = personIdentifier()
    crdMockServer.givenReleaseDatesNotFound(personIdentifier)
    assertDoesNotThrow { merge.executeFor(personIdentifier) }
  }

  @Test
  fun `new calculation event can create release record`() {
    val personIdentifier = personIdentifier()
    val prisoner = prisonerSearch.givenPrisoner(prisoner(prisonCode(), personIdentifier))
    val releaseDate = crdMockServer.givenCalculatedReleaseDate(
      personIdentifier,
      releaseDate(AutoReleaseType.CRD, LocalDate.now().plusDays(14)),
    )

    sendDomainEvent(calculatedDatesChanged(personIdentifier))

    waitUntil { findActiveReleaseFor(personIdentifier) != null }

    val person = requireNotNull(findPersonSummary(personIdentifier))
    person verifyAgainst prisoner

    val release = requireNotNull(findActiveReleaseFor(personIdentifier))
    assertThat(release.autoReleaseDate).isEqualTo(releaseDate.date)
    assertThat(release.groupedDates?.autoDates?.first())
      .isEqualTo(AutoReleaseDate(AutoReleaseType.CRD, releaseDate.date))
  }

  @Test
  fun `existing release is updated when event received`() {
    val existing = givenRelease(
      release(
        groupedDates = GroupedReleaseDates(
          listOf(
            AutoReleaseDate(
              AutoReleaseType.CRD,
              LocalDate.now().plusDays(14),
            ),
          ),
          listOf(),
        ),
      ),
    )
    val personIdentifier = existing.person.identifier
    val releaseDates = crdMockServer.givenCalculatedReleaseDates(
      personIdentifier,
      listOf(
        releaseDate(AutoReleaseType.CRD, LocalDate.now().plusDays(14)),
        releaseDate(ApprovedReleaseType.APD, LocalDate.now().plusDays(21)),
      ),
    )

    sendDomainEvent(calculatedDatesChanged(personIdentifier))

    waitUntil { (findActiveReleaseFor(personIdentifier)?.version ?: 0) > 0 }

    val release = requireNotNull(findActiveReleaseFor(personIdentifier))
    assertThat(release.approvedReleaseDate).isEqualTo(releaseDates.last().date)
    assertThat(release.autoReleaseDate).isEqualTo(releaseDates.first().date)
    assertThat(release.groupedDates?.autoDates?.first())
      .isEqualTo(AutoReleaseDate(AutoReleaseType.CRD, releaseDates.first().date))
    assertThat(release.groupedDates?.approvedDates?.first())
      .isEqualTo(ApprovedReleaseDate(ApprovedReleaseType.APD, releaseDates.last().date))
  }

  private fun calculatedDatesChanged(personIdentifier: String): CalculatedReleaseDatesChanged = CalculatedReleaseDatesChanged(
    ReleaseDatesChangedInformation(personIdentifier),
    PersonReference.withIdentifier(personIdentifier),
  )
}
