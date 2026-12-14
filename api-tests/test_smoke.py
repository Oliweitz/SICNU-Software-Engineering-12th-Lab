"""核心链路接口冒烟测试（pytest + requests）。

只读为主：健康检查、登录、任务列表、试讲列表、日志慢接口统计。
写入型用例（提交试讲并查询报告）默认跳过，设置环境变量 SMOKE_WRITE=1 后启用。

运行：
    pip install -r api-tests/requirements.txt
    pytest -v api-tests/
环境变量：
    API_BASE_URL     后端地址，默认 http://localhost:8080
    SMOKE_USERNAME   默认 admin（dev 种子账号，用于只读与日志接口）
    SMOKE_PASSWORD   默认 admin123
    SMOKE_STUDENT_USERNAME  默认 student（提交试讲写入用例使用）
    SMOKE_STUDENT_PASSWORD  默认 student123
    SMOKE_WRITE      1 = 额外执行提交试讲写入用例
"""

import os

import pytest
import requests

BASE_URL = os.getenv("API_BASE_URL", "http://localhost:8080").rstrip("/")
USERNAME = os.getenv("SMOKE_USERNAME", "admin")
PASSWORD = os.getenv("SMOKE_PASSWORD", "admin123")
STUDENT_USERNAME = os.getenv("SMOKE_STUDENT_USERNAME", "student")
STUDENT_PASSWORD = os.getenv("SMOKE_STUDENT_PASSWORD", "student123")
TIMEOUT = 15


@pytest.fixture(scope="session")
def api():
    session = requests.Session()
    try:
        resp = session.get(f"{BASE_URL}/actuator/health", timeout=TIMEOUT)
    except requests.RequestException as exc:
        pytest.skip(f"后端服务不可用（{BASE_URL}）：{exc}")
    if resp.status_code != 200:
        pytest.skip(f"/actuator/health 返回 {resp.status_code}，跳过冒烟测试")
    return session


def login_as(api, username, password):
    captcha_resp = api.get(f"{BASE_URL}/api/v1/auth/captcha", timeout=TIMEOUT)
    assert captcha_resp.status_code == 200
    captcha = captcha_resp.json()
    assert captcha["code"] == 0, captcha
    data = captcha["data"]
    captcha_code = data.get("debugCode") or os.getenv("SMOKE_CAPTCHA_CODE", "")
    if not captcha_code:
        pytest.skip("验证码未回显（非 dev 环境）；请使用 dev profile 或设置 SMOKE_CAPTCHA_CODE")
    payload = {
        "username": username,
        "password": password,
        "captchaId": data["captchaId"],
        "captchaCode": captcha_code,
    }
    login_resp = api.post(f"{BASE_URL}/api/v1/auth/login", json=payload, timeout=TIMEOUT)
    assert login_resp.status_code == 200
    login = login_resp.json()
    assert login["code"] == 0, login
    return login["data"]["token"]


@pytest.fixture(scope="session")
def token(api):
    return login_as(api, USERNAME, PASSWORD)


@pytest.fixture(scope="session")
def student_token(api):
    return login_as(api, STUDENT_USERNAME, STUDENT_PASSWORD)


def auth_headers(token):
    return {"Authorization": f"Bearer {token}"}


def test_health(api):
    body = api.get(f"{BASE_URL}/actuator/health", timeout=TIMEOUT).json()
    assert body.get("status") == "UP"


def test_tasks_page(api, token):
    resp = api.get(
        f"{BASE_URL}/api/v1/tasks",
        params={"pageNum": 1, "pageSize": 10},
        headers=auth_headers(token),
        timeout=TIMEOUT,
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["code"] == 0, body
    assert "records" in body["data"]


def test_trials_page(api, token):
    resp = api.get(
        f"{BASE_URL}/api/v1/trials",
        params={"pageNum": 1, "pageSize": 10},
        headers=auth_headers(token),
        timeout=TIMEOUT,
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["code"] == 0, body
    assert "records" in body["data"]


def test_slow_stats(api, token):
    resp = api.get(
        f"{BASE_URL}/api/v1/logs/slow-stats",
        params={"hours": 24, "top": 5},
        headers=auth_headers(token),
        timeout=TIMEOUT,
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["code"] == 0, body
    for key in ("p50", "p95", "p99", "endpoints"):
        assert key in body["data"]


def test_unauthorized_rejected(api):
    resp = api.get(f"{BASE_URL}/api/v1/tasks", timeout=TIMEOUT)
    assert resp.status_code == 401


@pytest.mark.skipif(os.getenv("SMOKE_WRITE") != "1", reason="设置 SMOKE_WRITE=1 后执行写入型用例")
def test_submit_trial_and_report(api, student_token):
    tasks = api.get(
        f"{BASE_URL}/api/v1/tasks",
        params={"pageNum": 1, "pageSize": 100},
        headers=auth_headers(student_token),
        timeout=TIMEOUT,
    ).json()
    records = tasks["data"]["records"]
    if not records:
        pytest.skip("库中没有任务，无法提交试讲")
    todo = next((item for item in records if not item.get("myTrialId")), None)
    if todo is None:
        pytest.skip("该学生已提交全部可见任务；请发布新任务后再执行写入用例")
    task_id = todo["id"]
    submit = api.post(
        f"{BASE_URL}/api/v1/trials",
        headers=auth_headers(student_token),
        json={
            "taskId": task_id,
            "scriptText": "[导入] 同学们好，今天我们来学习分数的初步认识。[小结] 这节课我们认识了分数。",
            "durationActual": 10,
        },
        timeout=TIMEOUT,
    )
    assert submit.status_code == 200
    body = submit.json()
    assert body["code"] == 0, body
    trial_id = body["data"]["trialId"]
    report = api.get(
        f"{BASE_URL}/api/v1/reports/{trial_id}",
        headers=auth_headers(student_token),
        timeout=TIMEOUT,
    )
    assert report.status_code == 200
    report_body = report.json()
    assert report_body["code"] == 0, report_body
    assert report_body["data"]["trialId"] == trial_id
