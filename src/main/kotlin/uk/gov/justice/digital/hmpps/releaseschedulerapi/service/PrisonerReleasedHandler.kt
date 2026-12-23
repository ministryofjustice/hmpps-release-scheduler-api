package uk.gov.justice.digital.hmpps.releaseschedulerapi.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReferenceDataRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerReleased
import uk.gov.justice.digital.hmpps.releaseschedulerapi.model.action.CompleteRelease

@Service
class PrisonerReleasedHandler(
  private val rdRepository: ReferenceDataRepository,
  private val releaseRepository: ReleaseRepository,
) {
  @Transactional
  fun handle(pre: PrisonerReleased) {
    if (pre.additionalInformation.reason !in PERMANENT_RELEASES) return
    val rdProvider = rdRepository.rdProvider()
    releaseRepository.findActiveRelease(pre.getPersonIdentifier())
      ?.apply(CompleteRelease, rdProvider)
  }

  companion object {
    private val PERMANENT_RELEASES = listOf("RELEASED", "RELEASED_TO_HOSPITAL")
  }
}
