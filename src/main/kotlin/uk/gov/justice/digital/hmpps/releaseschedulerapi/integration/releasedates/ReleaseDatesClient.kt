package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.releasedates

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.retryOnTransientException

@Service
class ReleaseDatesClient(@Qualifier("crdWebClient") private val webClient: WebClient) {
  fun getReleaseDates(personIdentifier: String): CalculatedReleaseDates? = webClient
    .get()
    .uri(GET_PERSON_RELEASE_DATES, personIdentifier)
    .exchangeToMono { res ->
      when (res.statusCode()) {
        HttpStatus.NOT_FOUND -> Mono.empty()
        HttpStatus.OK -> res.bodyToMono<CalculatedReleaseDates>()
        else -> res.createError()
      }
    }
    .retryOnTransientException()
    .block()

  companion object {
    const val GET_PERSON_RELEASE_DATES = "/person/{personIdentifier}/release-dates"
  }
}
