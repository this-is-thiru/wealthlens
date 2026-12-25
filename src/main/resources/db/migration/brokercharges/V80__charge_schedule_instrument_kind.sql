-- W-651: a rate card may name the kind of instrument it prices (InstrumentKind), so an exchange-traded fund, which trades as a share,
-- has its own statutory cards. Null on every card stored before, and matches any kind.
ALTER TABLE brokercharges.charge_schedules ADD COLUMN instrument_kind TEXT;
