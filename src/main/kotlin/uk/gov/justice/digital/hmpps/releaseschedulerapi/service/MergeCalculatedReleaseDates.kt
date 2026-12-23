package uk.gov.justice.digital.hmpps.releaseschedulerapi.service

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.Release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReferenceDataRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.releasedates.ReleaseDatesClient
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.releasedates.asGroupedDates
import java.time.LocalDateTime

@Service
class MergeCalculatedReleaseDates(
  private val transactionTemplate: TransactionTemplate,
  private val crdClient: ReleaseDatesClient,
  private val personSummaryService: PersonSummaryService,
  private val rdRepository: ReferenceDataRepository,
  private val releaseRepository: ReleaseRepository,
) {
  fun executeFor(personIdentifier: String) {
    val releaseDates = crdClient.getReleaseDates(personIdentifier)?.dates ?: return
    val person = personSummaryService.getWithSave(personIdentifier)
    transactionTemplate.executeWithoutResult {
      val rdProvider = rdRepository.rdProvider()
      releaseRepository.findActiveRelease(personIdentifier)
        ?.setReleaseDates(releaseDates.asGroupedDates())
        ?: releaseRepository.save(
          Release(
            person,
            rdProvider.get(ReleaseStatus.Code.PENDING.name),
            null,
            null,
            null,
            releaseDates.asGroupedDates(),
            LocalDateTime.now(),
            null,
            null,
            false,
          ),
        )
    }
  }
}
