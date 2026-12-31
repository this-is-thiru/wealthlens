package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.compute.FamilyDrafts.Member;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads one tax year of several people kept under one login, side by side (W-967); nothing is stored. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class FamilyYearService {

    static final List<String> NOT_INCLUDED = List.of("Each person is taxed alone; only their bills are added up",
            "A deduction left unused counts only for what a person really pays or invests",
            "This view leaves out a house or business given away, a child's gains from selling shares, reinvested income"
                    + " and which parent counted the child's income in an earlier year.",
            "The app does not check whether the child is a minor.");

    private final FamilyMemberRepository familyMemberRepository;
    private final FamilyDrafts familyDrafts;
    private final EngineInputsAssembler assembler;
    private final DraftComputationService computationService;
    private final DraftCompletenessService completenessService;
    private final CapitalGainsAdapter capitalGainsAdapter;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if a draft is not this account's or is not ready to compute, two are one person's or of different
     *     years, or one is a Hindu undivided family's
     */
    public FamilyYear year(String email, FamilyYearRequest request) {
        List<Member> members = familyDrafts.read(email, request.drafts());
        boolean hasChildren = members.stream().flatMap(member -> member.owned().inputs().entered().incomeOfOthers().stream())
                .anyMatch(entry -> entry.childMemberId().isPresent());
        List<YearView> views = members.stream().map(member -> view(email, member, hasChildren)).toList();
        List<FamilyYear.Person> people = views.stream().map(view -> person(email, view, views)).toList();
        return new FamilyYear(members.getFirst().year().label(), people, sum(people.stream().map(person -> person.year().asItStands().bill())),
                sum(people.stream().map(person -> person.year().cheapest().bill())),
                Stream.concat(NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList());
    }

    private record YearView(Member member, EngineInputsAssembler.Assembled assembled, EngineInputs standing, List<FamilyMember> children) {
        private List<IncomeOfAnother> entries() {
            return standing.entered().incomeOfOthers();
        }

        private boolean includes(FamilyMember child) {
            return entries().stream().anyMatch(entry -> entry.childMemberId().filter(child.getId()::equals).isPresent());
        }
    }

    private YearView view(String email, Member member, boolean hasChildren) {
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, member.owned(), taxLaw.defaultRegime(member.year()),
                LocalDate.now(clock));
        List<FamilyMember> children = hasChildren
                ? familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(member.profile().getId())
                    .stream().filter(relative -> relative.getRelationship() == FamilySnapshot.Relationship.CHILD).toList()
                : List.of();
        return new YearView(member, assembled, assembler.asItStands(assembled).inputs(), children);
    }

    private FamilyYear.Person person(String email, YearView view, List<YearView> views) {
        Member member = view.member();
        EngineInputs standing = view.standing();
        boolean coarse = !member.owned().inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new FamilyYear.Person(member.owned().draft().getId(), member.profile().getId(), member.profile().getName(),
                member.owned().draft().getCurrentRevision(), computationService.side(view.assembled()),
                taxCalculator.taxFreeGains(standing).stream().map(gain -> new FamilyYear.UnusedGain(gain.rule(),
                        taxLaw.ruleName(member.year(), gain.rule()), gain.limit(), gain.left())).toList(),
                taxCalculator.capitalLossesToCarry(standing).stream().map(LossesToCarry.Loss::of).toList(),
                completenessService.deductionRooms(standing),
                member.profile().tradeHolder().map(holder -> capitalGainsAdapter.giftedSalesFor(email, holder, member.year())).orElseGet(List::of),
                view.entries().stream().map(entry -> included(entry, view, views)).toList(), coarse,
                coarse ? Optional.of(computationService.coarseSentence(member.year())) : Optional.empty());
    }

    private FamilyYear.IncludedIncome included(IncomeOfAnother entry, YearView view, List<YearView> views) {
        Optional<FamilyMember> child = entry.childMemberId().map(id -> view.children().stream()
                .filter(member -> member.getId().equals(id)).findFirst()
                .orElseThrow(() -> new BadRequestException("Select a child from this taxpayer's family.")));
        return new FamilyYear.IncludedIncome(entry.relation(), child.map(FamilyMember::getName), entry.item().beforeTax(),
                child.flatMap(member -> advice(view, member, views)));
    }

    private Optional<String> advice(YearView view, FamilyMember child, List<YearView> views) {
        Optional<String> advice = Optional.empty();
        Money own = withoutChild(view, child);
        Money greatest = own;
        for (YearView other : views) {
            if (other == view) {
                continue;
            }
            for (FamilyMember match : other.children()) {
                if (!match.getName().equals(child.getName()) || !match.getDateOfBirth().equals(child.getDateOfBirth())) {
                    continue;
                }
                String name = other.member().profile().getName();
                boolean twice = other.includes(match);
                Money income = withoutChild(other, match);
                if (twice) {
                    return Optional.of("This child's income is counted twice, here and on " + name + "'s draft."
                            + (income.isGreaterThan(own) ? " Enter it only on " + name + "'s draft." : ""));
                }
                if (income.isGreaterThan(greatest)) {
                    greatest = income;
                    advice = Optional.of("Enter this child's income on " + name + "'s draft because their income is higher without it.");
                }
            }
        }
        return advice;
    }

    private Money withoutChild(YearView view, FamilyMember child) {
        List<IncomeOfAnother> remaining = view.entries().stream()
                .filter(entry -> entry.childMemberId().filter(child.getId()::equals).isEmpty()).toList();
        return taxCalculator.compute(view.standing().withIncomeOfOthers(remaining)).figures().totalIncome();
    }

    private static Money sum(Stream<Money> bills) {
        return bills.reduce(Money.ZERO, Money::plus);
    }
}
