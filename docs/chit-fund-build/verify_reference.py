"""Independent Actual/365 oracle for the four worked cases in REVIEW.md."""

from datetime import date
from decimal import Decimal, localcontext
from fractions import Fraction


DATES = tuple(date(2026 + month // 12, 1 + month % 12, 1) for month in range(20))
DAYS = tuple((day - DATES[0]).days for day in DATES)
INITIAL_PRIZE = 900_000
BASE_PAYMENT = 50_000
BENCHMARK = Decimal("0.08")

# Each interval is in x = (1 + rate)^(-1/365), expressed as exact rationals.
CASES = (
    ("A", {}, 0, 0, (0, 0), ()),
    ("B", {11: 47_500}, 0, 0, (0, 0), ()),
    ("C", {}, 100_000, 1, (0, 2), (("1.001", "1.002"), ("1.022", "1.024"))),
    ("D", {11: 0, 12: 0}, 0, 1, (1, 0), (("0.999", "0.9995"),)),
)


def variations(coefficients):
    signs = [value > 0 for value in coefficients if value]
    return sum(first != second for first, second in zip(signs, signs[1:]))


def shifted_by_one(coefficients):
    """Return ascending coefficients of P(1+x) using exact integer arithmetic."""
    shifted = list(coefficients)
    for start in reversed(range(len(shifted) - 1)):
        for index in range(start, len(shifted) - 1):
            shifted[index] += shifted[index + 1]
    return shifted


def remove_unit_roots(coefficients):
    """Repeatedly divide by x-1 while P(1) is exactly zero."""
    multiplicity = 0
    while sum(coefficients) == 0:
        quotient = [0] * (len(coefficients) - 1)
        quotient[-1] = coefficients[-1]
        for index in reversed(range(len(quotient) - 1)):
            quotient[index] = coefficients[index + 1] + quotient[index + 1]
        assert -quotient[0] == coefficients[0]
        coefficients = quotient
        multiplicity += 1
    return coefficients, multiplicity


def exact_value(coefficients, x):
    """Return P(x) times the positive common denominator x.denominator**degree."""
    degree = len(coefficients) - 1
    return sum(
        coefficient * x.numerator**power * x.denominator ** (degree - power)
        for power, coefficient in enumerate(coefficients)
        if coefficient
    )


def bracket_root(net, coefficients, lower_text, upper_text):
    assert exact_value(coefficients, Fraction(lower_text)) * exact_value(
        coefficients, Fraction(upper_text)
    ) < 0
    lower, upper = Decimal(lower_text), Decimal(upper_text)

    def terms(x):
        return [amount * x**days for amount, days in zip(net, DAYS)]

    lower_positive = sum(terms(lower)) > 0
    for _ in range(165):
        midpoint = (lower + upper) / 2
        if (sum(terms(midpoint)) > 0) == lower_positive:
            lower = midpoint
        else:
            upper = midpoint
    x = (lower + upper) / 2
    discounted = terms(x)
    residual = abs(sum(discounted)) / sum(map(abs, discounted))
    assert residual < Decimal("1e-40")
    return x**-365 - 1, residual


def report():
    with localcontext() as context:
        context.prec = 60
        for name, overrides, deferred, expected_multiplicity, expected_bounds, intervals in CASES:
            payments = [overrides.get(month, BASE_PAYMENT) for month in range(1, 21)]
            net = [-payment for payment in payments]
            net[9] += INITIAL_PRIZE
            net[-1] += deferred
            polynomial = [0] * (DAYS[-1] + 1)
            for day, amount in zip(DAYS, net):
                polynomial[day] = amount
            without_unit, multiplicity = remove_unit_roots(polynomial)
            less_than_one = variations(shifted_by_one(without_unit[::-1]))
            more_than_one = variations(shifted_by_one(without_unit))
            assert multiplicity == expected_multiplicity
            assert (less_than_one, more_than_one) == expected_bounds
            assert sum(Decimal(upper) < 1 for _, upper in intervals) == less_than_one
            assert sum(Decimal(lower) > 1 for lower, _ in intervals) == more_than_one
            assert all(
                Decimal(current[1]) < Decimal(following[0])
                for current, following in zip(intervals, intervals[1:])
            )

            roots = [(Decimal(0), Decimal(0))] if multiplicity else []
            roots.extend(bracket_root(net, polynomial, *interval) for interval in intervals)
            npv = sum(
                Decimal(amount) * (1 + BENCHMARK) ** (-Decimal(day) / 365)
                for day, amount in zip(DAYS, net)
            )
            paid, received = sum(payments), INITIAL_PRIZE + deferred
            remaining = sum(payments[10:])
            print(
                f"{name}  paid {paid:,}  received {received:,}  remaining {remaining:,}"
                f"  nominal {received - paid:,}  XNPV {npv:.15f}"
            )
            print(f"   x=1 multiplicity {multiplicity}; open-interval bounds {expected_bounds}")
            for rate, residual in sorted(roots):
                print(f"   annual rate {rate:.18f}   relative residual {residual:.2E}")


if __name__ == "__main__":
    report()
