package uk.gov.justice.digital.hmpps.releaseschedulerapi.service

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.set
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.DataSource
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReferenceDataRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerMerged
import uk.gov.justice.digital.hmpps.releaseschedulerapi.model.action.CompleteRelease

@Service
class PersonMergedHandler(
  private val transaction: TransactionTemplate,
  private val personSummaryService: PersonSummaryService,
  private val rdRepository: ReferenceDataRepository,
  private val releaseRepository: ReleaseRepository,
) {
  fun handle(de: PrisonerMerged) {
    val toPerson = personSummaryService.getWithSave(de.additionalInformation.nomsNumber)
    transaction.executeWithoutResult {
      SchedulerContext.get().copy(reason = PrisonerMerged.DESCRIPTION, source = DataSource.NOMIS).set()
      personSummaryService.findPersonSummary(de.additionalInformation.removedNomsNumber)?.let {
        val currentlyActive = releaseRepository.findActiveRelease(de.additionalInformation.nomsNumber)
        releaseRepository.findAllByPersonIdentifier(it.identifier).forEach { release ->
          release.applyPerson(toPerson)
          if (release.status.code != ReleaseStatus.Code.COMPLETED.name && currentlyActive != null) {
            release.apply(CompleteRelease, rdRepository.rdProvider())
          }
        }
        personSummaryService.remove(it)
      }
    }
  }
}
