"""Drives the app as a person would, for fast-image.sh (W-971): fast-image-check.py <train|open|closed> <container> <database>.

train: the calls whose classes the start-up cache should hold. open: the same calls on the finished image, each must succeed.
closed: registration refused, the person of "open" signs in and finds the trade.
"""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

MODE, CONTAINER, DATABASE = sys.argv[1:]
BASE = 'http://127.0.0.1:8080/api/v1'
EMAIL, PASSWORD = 'check@example.com', 'made-up-pass-for-this-check-1'


def run(*command):
    return subprocess.run(command, capture_output=True, text=True, check=True).stdout.strip()


def sql(query):
    return run('docker', 'exec', 'fast-pg', 'psql', '-U', 'postgres', '-d', DATABASE, '-Atc', query)


def call(method, path, body=None, token=None, headers=None):
    headers = {'Content-Type': 'application/json', **(headers or {})}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = None if body is None else json.dumps(body).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(BASE + path, data, headers, method=method), timeout=60) as answer:
            return answer.status, answer.read().decode()
    except urllib.error.HTTPError as refusal:
        return refusal.code, refusal.read().decode()
    except OSError as failure:
        return 0, str(failure)


def must(what, answer):
    if answer[0] not in (200, 201, 204):
        sys.exit(f'{what} failed: {answer}')
    print('ok:', what, flush=True)
    return answer[1]


def wait_until_started():
    begun = time.time()
    while call('GET', '/public/settings/time-zone')[0] != 200:
        running = run('docker', 'inspect', '-f', '{{.State.Running}}', CONTAINER) == 'true'
        if not running or time.time() - begun > 300:
            subprocess.run(['docker', 'logs', '--tail', '80', CONTAINER], check=False)
            sys.exit('The app did not start')
        time.sleep(1)
    print(f'ok: started in {time.time() - begun:.0f} s', flush=True)


def register(email):
    version = json.loads(must('read the privacy notice', call('GET', '/public/privacy/rights')))['version']
    return call('POST', '/public/auth/register', {'email': email, 'password': PASSWORD, 'privacyNoticeVersion': version})


def sign_in():
    return json.loads(must('sign in', call('POST', '/public/auth/login', {'email': EMAIL, 'password': PASSWORD})))['access_token']


def isin(body):
    digits = ''.join(str(int(c, 36)) for c in body)
    total = sum(sum(divmod(int(d) * (2 if i % 2 == 0 else 1), 10)) for i, d in enumerate(reversed(digits)))
    return body + str(-total % 10)


def hold_a_share(token):
    must('put a stock on file', call('POST', '/admin/portfolio/instruments/confirmations', {'instruments': [{
        'stockCode': 'MADEUP', 'name': 'Made Up Limited', 'kind': 'COMPANY_SHARE', 'category': None, 'underlying': None,
        'identifiers': [{'kind': 'ISIN', 'brokerName': None, 'value': isin('INE000A0101'), 'validFrom': None, 'validTo': None}],
        'bondFacts': None, 'maturesOn': None}]}, token))
    must('add a trade', call('POST', '/me/portfolio/transaction/v2', {
        'stockCode': 'MADEUP', 'stockName': 'Made Up Limited', 'exchangeName': 'NSE', 'brokerName': 'ZERODHA', 'price': 10, 'assetType': 'EQUITY',
        'quantity': 1, 'transactionType': 'BUY', 'transactionDate': '2026-08-03', 'brokerCharges': 3}, token))


def see_the_share(token):
    if 'MADEUP' not in must('read the trades', call('GET', '/me/portfolio/transactions', token=token)):
        sys.exit('The trade is not in the list')


def compute_tax(token):
    must('add a tax profile', call('POST', '/me/tax/profiles', {
        'name': 'Self', 'pan': 'ABCDE1234F', 'kind': 'INDIVIDUAL', 'dateOfBirth': '1985-06-01', 'residentialStatus': 'RESIDENT',
        'accountHolderId': None}, token))
    profile = sql(f"select id from tax.tax_profiles where email = '{EMAIL}'")
    must('add a draft', call('POST', f'/me/tax/profiles/{profile}/workspaces/2026/drafts', {'label': 'Mine'}, token))
    draft = sql(f"select id from tax.tax_filing_drafts where profile_id = '{profile}'")
    must('enter a salary', call('PATCH', f'/me/tax/drafts/{draft}', [
        {'op': 'add', 'path': '/entered/employments/-', 'value': {
            'id': 'e1', 'components': [{'code': {'value': 'BASIC'}, 'annualAmount': {'amountInRupees': 2400000}}],
            'termsIncludeDearnessAllowance': False, 'employerKind': 'OTHER', 'dearnessAllowanceCountsForRetirement': False, 'companyEmployer': None}},
        {'op': 'replace', 'path': '/filing/dueDate', 'value': '2027-07-31'},
        {'op': 'replace', 'path': '/filing/taxAtSource', 'value': {'amountInRupees': 0}}], token, {'If-Match': '"rev-0"'}))
    must('compute the tax', call('POST', f'/me/tax/drafts/{draft}/compute', {'regime': 'NEW_TAX_REGIME'}, token))


wait_until_started()
if MODE == 'closed':
    status, answer = register('second@example.com')
    if status != 400 or 'REGISTRATION_CLOSED' not in answer:
        sys.exit(f'Registration is not closed: {status} {answer}')
    print('ok: a new sign-up is refused')
    see_the_share(sign_in())
else:
    must('register', register(EMAIL))
    sql("update identity.user_details set roles = 'SUPER_USER'")
    person = sign_in()
    hold_a_share(person)
    see_the_share(person)
    compute_tax(person)
    must('open the overview', call('GET', '/admin/overview', token=person))
