package ru.scarlet.table

import kotlinx.serialization.Serializable
import java.math.BigInteger

internal const val BLACKJACK_ADVANCED_PICK = "advanced"
internal const val BLACKJACK_MAX_HANDS = 4

@Serializable
data class BlackjackHand(
    val cards: List<Int>,
    val stake: String,
    val ended: Boolean = false,
    val splitAces: Boolean = false
)

@Serializable
data class BlackjackState(
    val hands: List<BlackjackHand>,
    val activeIndex: Int = 0,
    val insuranceOffered: Boolean = false,
    val insuranceStake: String = "0"
)

internal fun blackjackInsuranceCost(round: Round): BigInteger =
    (round.blackjack?.hands?.firstOrNull()?.stake ?: round.stake).bi() / 2.toBigInteger()

internal fun canSplitBlackjack(round: Round, balance: String): Boolean {
    val state = round.blackjack ?: return false
    val hand = state.hands.getOrNull(state.activeIndex) ?: return false
    return !state.insuranceOffered && state.hands.size < BLACKJACK_MAX_HANDS && !hand.ended &&
        hand.cards.size == 2 && cardRank(hand.cards[0]) == cardRank(hand.cards[1]) && hand.stake.bi() <= balance.bi()
}

internal data class BlackjackUpdate(val wallet: Wallet, val round: Round, val detail: String? = null, val paid: BigInteger = zero)

internal object Blackjack {
    fun start(wallet: Wallet, round: Round): BlackjackUpdate {
        val offer = cardRank(round.house.first()) == 1 && blackjackInsuranceCost(round) > zero
        val state = BlackjackState(listOf(BlackjackHand(round.cards, round.stake)), insuranceOffered = offer)
        val active = round.copy(blackjack = state)
        return if (offer) BlackjackUpdate(wallet, active) else afterInsurance(wallet, active)
    }

    fun act(wallet: Wallet, round: Round, kind: String): BlackjackUpdate {
        val state = checkNotNull(round.blackjack)
        if (state.insuranceOffered) {
            requirePlay(kind == "insure" || kind == "decline", "Сначала примите или отклоните страховку")
            val insurance = if (kind == "insure") blackjackInsuranceCost(round) else zero
            val account = reserve(wallet, insurance)
            val total = round.stake.bi() + insurance
            return afterInsurance(account, round.copy(stake = total.toString(),
                blackjack = state.copy(insuranceOffered = false, insuranceStake = insurance.toString())))
        }
        val hand = state.hands[state.activeIndex]
        requirePlay(!hand.ended, "Эта рука уже завершена")
        if (kind == "split") {
            requirePlay(canSplitBlackjack(round, wallet.balance), "Разделение недоступно")
            return split(wallet, round, state, hand)
        }
        requirePlay(kind == "hit" || kind == "stand" || kind == "double", "Выберите игровое действие")
        val extra = if (kind == "double") {
            requirePlay(hand.cards.size == 2 && !hand.splitAces, "Удвоение недоступно")
            hand.stake.bi()
        } else zero
        val account = reserve(wallet, extra)
        val takeCard = kind != "stand"
        val cards = if (takeCard) hand.cards + round.deck.first() else hand.cards
        val nextHand = hand.copy(cards = cards, stake = (hand.stake.bi() + extra).toString(),
            ended = kind != "hit" || blackjackTotal(cards) >= 21)
        val hands = state.hands.mapIndexed { index, old -> if (index == state.activeIndex) nextHand else old }
        return advance(account, round.copy(stake = (round.stake.bi() + extra).toString(),
            deck = if (takeCard) round.deck.drop(1) else round.deck), state.copy(hands = hands))
    }

    private fun reserve(wallet: Wallet, amount: BigInteger): Wallet {
        val balance = wallet.balance.bi()
        requirePlay(amount <= balance, "Недостаточно фишек")
        return wallet.copy(balance = (balance - amount).toString())
    }

    private fun split(wallet: Wallet, round: Round, state: BlackjackState, hand: BlackjackHand): BlackjackUpdate {
        val splitAces = cardRank(hand.cards.first()) == 1
        val split = hand.cards.mapIndexed { index, card ->
            val cards = listOf(card, round.deck[index])
            BlackjackHand(cards, hand.stake, ended = splitAces || blackjackTotal(cards) == 21, splitAces = splitAces)
        }
        val hands = state.hands.take(state.activeIndex) + split + state.hands.drop(state.activeIndex + 1)
        val extra = hand.stake.bi()
        return advance(reserve(wallet, extra),
            round.copy(stake = (round.stake.bi() + extra).toString(), deck = round.deck.drop(2)), state.copy(hands = hands))
    }

    private fun afterInsurance(wallet: Wallet, round: Round): BlackjackUpdate {
        val state = checkNotNull(round.blackjack)
        val hand = state.hands.single()
        val playerNatural = blackjackTotal(hand.cards) == 21
        val dealerNatural = blackjackTotal(round.house) == 21
        if (!playerNatural && !dealerNatural) return BlackjackUpdate(wallet, round)
        val paid = when {
            playerNatural && dealerNatural -> hand.stake.bi()
            playerNatural -> hand.stake.bi() * 5.toBigInteger() / 2.toBigInteger()
            else -> zero
        }
        val title = when {
            playerNatural && dealerNatural -> "Blackjack у обоих. Ставка возвращена"
            playerNatural -> "Натуральный Blackjack с двух карт"
            else -> "Blackjack у дилера"
        }
        val insurance = state.insuranceStake.bi()
        val insurancePaid = if (dealerNatural) insurance * 3.toBigInteger() else zero
        return BlackjackUpdate(wallet, round, title + insuranceResult(insurance, insurancePaid), paid + insurancePaid)
    }

    private fun advance(wallet: Wallet, round: Round, state: BlackjackState): BlackjackUpdate {
        val active = state.hands.indexOfFirst { !it.ended }
        if (active >= 0) return BlackjackUpdate(wallet, round.copy(cards = state.hands[active].cards,
            blackjack = state.copy(activeIndex = active)))

        val dealer = round.house.toMutableList()
        val totals = state.hands.map { blackjackTotal(it.cards) }
        var drawn = 0
        if (totals.any { it <= 21 }) {
            while (blackjackTotal(dealer) < 17) dealer.add(round.deck[drawn++])
        }
        val dealerTotal = blackjackTotal(dealer)
        val payouts = totals.mapIndexed { i, total ->
            val stake = state.hands[i].stake.bi()
            when {
                total > 21 -> zero
                dealerTotal > 21 || total > dealerTotal -> stake * 2.toBigInteger()
                total == dealerTotal -> stake
                else -> zero
            }
        }
        val detail = payouts.mapIndexed { index, paid ->
            val label = if (payouts.size == 1) "Ваша рука" else "Рука ${index + 1}"
            "$label · ${totals[index]} очков · выплата ${paid.toString().prettyChips()}"
        }.joinToString("\n") + insuranceResult(state.insuranceStake.bi(), zero)
        return BlackjackUpdate(wallet, round.copy(house = dealer, blackjack = state), detail, payouts.sumOf { it })
    }

    private fun insuranceResult(stake: BigInteger, paid: BigInteger): String =
        if (stake > zero) "\nСтраховка ${stake.toString().prettyChips()} · выплата ${paid.toString().prettyChips()}" else ""
}
