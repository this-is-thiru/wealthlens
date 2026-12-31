package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.DeductionPayment;
import com.thiru.wealthlens.tax.engine.api.DeductionRoom;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Parent;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Payer;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Payment;
import com.thiru.wealthlens.tax.planning.compute.FamilyPlan.Person;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Compares one change at a time across an agreed family year (W-969). Sale trials must run outside any enclosing transaction. */
@Service
@RequiredArgsConstructor
public class FamilyPlanService {
    static final List<String> NOT_INCLUDED = List.of(
            "Check whether the person paying can claim the deduction.",
            "For life insurance or a provident fund account, check whether it is for the person paying, their spouse or any of their children.",
            "For health insurance, check whether it covers the person paying, their spouse and dependent children, or their own parents.",
            "The comparison leaves out splitting a payment or sale, shared rent and shared home loans.",
            "It leaves out moving money or shares between people because the law may still tax the giver.",
            "Prices are the ones you entered.", SaleYearReader.SMALL_CHANGES);
    static final String NO_SAVING = "This payment saves nobody tax.";
    static final String SAME_BILL = "It makes no difference who pays.";

    private final FamilyDrafts familyDrafts;
    private final EngineInputsAssembler assembler;
    private final DraftComputationService computation;
    private final TaxOptimiser optimiser;
    private final TaxLaw taxLaw;
    private final FamilyMemberRepository relatives;
    private final FamilySales familySales;
    private final Clock clock;

    private record Room(EngineInputs inputs, DeductionRoom room) {
        private Money amount() {
            return room.room();
        }
    }

    private record Year(Person person, EngineInputsAssembler.Assembled assembled, DraftWhatIf.Side before, Map<DeductionPayment, Room> rooms) {
    }

    /** Validate every draft before a refusal can be treated as belonging to just one sale. */
    public FamilyPlan plan(String email, FamilyPlanRequest request) {
        List<FamilyPlanRequest.Sale> sales = request.salesToTry();
        LocalDate today = LocalDate.now(clock);
        List<Year> years = familyDrafts.read(email, request.drafts()).stream().map(member -> year(email, member, today)).toList();
        Money standing = years.stream().map(year -> year.before().asItStands().bill()).reduce(Money.ZERO, Money::plus);
        Money cheapest = years.stream().map(year -> year.before().cheapest().bill()).reduce(Money.ZERO, Money::plus);
        List<Payment> payments = new ArrayList<>();
        for (DeductionPayment payment : DeductionPayment.values()) {
            List<Year> payers = years.stream().filter(year -> year.rooms().containsKey(payment)).toList();
            if (payers.size() < 2) {
                continue;
            }
            if (payment == DeductionPayment.HEALTH_PARENTS) {
                sharedParents(payers).forEach((sharing, parents) -> payments.add(compare(payment, parents,
                        payers.stream().filter(payer -> sharing.contains(payer.person())).toList(), standing, cheapest)));
            } else {
                payments.add(compare(payment, List.of(), payers, standing, cheapest));
            }
        }
        return new FamilyPlan(years.getFirst().assembled().inputs().taxYear().label(), standing, cheapest, payments,
                sales.isEmpty() ? Optional.empty() : Optional.of(familySales.compare(email, sales, years.stream().map(Year::person).toList(), standing)),
                Stream.of(NOT_INCLUDED, FamilyYearService.NOT_INCLUDED, DraftComputationService.NOT_INCLUDED).flatMap(List::stream).toList());
    }

    private Year year(String email, FamilyDrafts.Member member, LocalDate today) {
        EngineInputsAssembler.Assembled assembled = assembler.assembleAsItStands(email, member.owned(), today);
        DraftWhatIf.Side before = computation.side(assembled);
        Map<DeductionPayment, Room> rooms = new EnumMap<>(DeductionPayment.class);
        if (assembled.draft().getStatus().isEditable() && !today.isAfter(member.year().endsOn())) {
            for (var regime : before.priced()) {
                EngineInputs inputs = assembled.inputs().under(new RegimeCode(regime.regime()));
                optimiser.roomToPay(inputs).forEach((payment, amount) -> rooms.merge(payment, new Room(inputs, amount),
                        (first, next) -> first.amount().isLessThan(next.amount()) ? next : first));
            }
        }
        return new Year(new Person(assembled.draft().getId(), member.profile().getName()), assembled, before, Map.copyOf(rooms));
    }

    /** The living parents each group of two or more shares; a payment covers all of a person's parents, so a group is compared once. */
    private Map<List<Person>, List<Parent>> sharedParents(List<Year> payers) {
        Map<Parent, List<Person>> groups = new LinkedHashMap<>();
        for (Year payer : payers) {
            relatives.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(payer.assembled().draft().getProfileId()).stream()
                    .filter(member -> member.getRelationship() == FamilySnapshot.Relationship.PARENT && member.getDateOfDeath() == null)
                    .map(member -> new Parent(member.getName(), member.getDateOfBirth())).distinct()
                    .forEach(parent -> groups.computeIfAbsent(parent, _ -> new ArrayList<>()).add(payer.person()));
        }
        Map<List<Person>, List<Parent>> shared = new LinkedHashMap<>();
        groups.forEach((parent, sharing) -> {
            if (sharing.size() >= 2) {
                shared.computeIfAbsent(sharing, _ -> new ArrayList<>()).add(parent);
            }
        });
        return shared;
    }

    private Payment compare(DeductionPayment payment, List<Parent> parents, List<Year> payers, Money standing, Money cheapest) {
        Year anyone = payers.getFirst();
        String plainName = taxLaw.ruleName(anyone.assembled().inputs().taxYear(), anyone.rooms().get(payment).room().rule());
        Money amount = payers.stream().map(year -> year.rooms().get(payment).amount()).min(Money::compareTo).orElseThrow();
        List<Payer> choices = payers.stream().map(year -> {
            EngineInputs paid = optimiser.paying(year.rooms().get(payment).inputs(), payment, amount);
            DraftWhatIf.Side after = computation.side(year.assembled().with(paid.entered()));
            DraftWhatIf.Change saved = DraftWhatIf.Change.between(after, year.before());
            return new Payer(year.person(), after, standing.minus(saved.asItStands()), saved.asItStands(),
                    cheapest.minus(saved.cheapest()), saved.cheapest());
        }).sorted(Comparator.comparing(Payer::billCheapest)).toList();
        Payer first = choices.getFirst();
        if (!SaleYearReader.raises(first.savedCheapest())) {
            return new Payment(payment, plainName, parents, amount, choices, Optional.empty(), Optional.of(NO_SAVING));
        }
        if (!SaleYearReader.raises(choices.get(1).billCheapest().minus(first.billCheapest()))) {
            return new Payment(payment, plainName, parents, amount, choices, Optional.empty(), Optional.of(SAME_BILL));
        }
        return new Payment(payment, plainName, parents, amount, choices, Optional.of(first.person()), Optional.empty());
    }
}
