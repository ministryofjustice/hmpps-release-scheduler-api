package uk.gov.justice.digital.hmpps.releaseschedulerapi.service

import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerReceived
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerReceivedInformation.Companion.BOOKING_SWITCHED_REASON
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.nomis.MigrationClient

@Service
class PrisonerReceivedHandler(
  private val mergeReleaseDates: MergeCalculatedReleaseDates,
  private val migrationClient: MigrationClient,
) {
  fun handle(pre: PrisonerReceived) {
    mergeReleaseDates.executeFor(pre.getPersonIdentifier())

    if (pre.additionalInformation.reason == BOOKING_SWITCHED_REASON) {
      migrationClient.requestRepair(pre.additionalInformation.nomsNumber)
    }
  }
}
