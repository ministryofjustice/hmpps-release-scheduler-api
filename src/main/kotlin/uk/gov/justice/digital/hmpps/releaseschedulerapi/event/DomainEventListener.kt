package uk.gov.justice.digital.hmpps.releaseschedulerapi.event

import io.awspring.cloud.sqs.annotation.SqsListener
import io.sentry.Sentry
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.MergeCalculatedReleaseDates
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PersonMergedHandler
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PersonUpdatedHandler
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PrisonerReceivedHandler
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PrisonerReleasedHandler
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.RefreshReleases

@Component
class DomainEventListener(
  private val jsonMapper: JsonMapper,
  private val personReceived: PrisonerReceivedHandler,
  private val personReleased: PrisonerReleasedHandler,
  private val personUpdated: PersonUpdatedHandler,
  private val personMerged: PersonMergedHandler,
  private val mergeCalculatedDates: MergeCalculatedReleaseDates,
  private val refreshReleases: RefreshReleases,
) {
  @SqsListener("hmppsdomaineventsqueue", factory = "hmppsQueueContainerFactoryProxy")
  fun handleDomainEvent(notification: Notification) {
    try {
      when (val event = jsonMapper.readValue<DomainEvent<*>>(notification.message)) {
        is PrisonerReceived -> personReceived.handle(event)
        is PrisonerReleased -> personReleased.handle(event)
        is PrisonerUpdated -> personUpdated.handle(event)
        is SentenceChanged, is CalculatedReleaseDatesChanged -> mergeCalculatedDates.executeFor(event.getPersonIdentifier())
        is PrisonerMerged -> personMerged.handle(event)

        is RefreshActiveReleases -> refreshReleases.active()
        is RefreshPrisonReleases -> refreshReleases.prison(event)
        else -> { /* no-op */ }
      }
    } catch (ex: Exception) {
      Sentry.captureException(ex)
      throw ex
    } finally {
      SchedulerContext.clear()
    }
  }
}
