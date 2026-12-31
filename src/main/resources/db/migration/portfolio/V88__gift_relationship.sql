-- What the receiver of a gift between two account holders was to the giver on that day; null until the owner says (W-968).
ALTER TABLE portfolio.security_movements ADD COLUMN receiver_relationship text;
