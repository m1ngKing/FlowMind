"""Small repeatable local retrieval check. Requires the configured BGE files."""
from knowledge import embed, query, Search

DOCUMENTS = [
    "松针会员积分自到账之日起有效期为十八个月，期满后自动清零。",
    "青岚相机保修期为三十六个月，凭发票可免费维修。",
    "蓝鲸耳机在购买后九十天内可免费换新。",
]
QUESTIONS = [
    ("会员的积分什么时候过期？", 0),
    ("青岚相机能保修多久？", 1),
    ("蓝鲸耳机可以换新吗？", 2),
    ("天气怎么样？", None),
    ("几点可以吃午饭？", None),
    ("会员积分能兑换现金吗？", None),
]


def evaluate():
    vectors = [embed([doc])[0] for doc in DOCUMENTS]
    correct = 0
    for question, expected in QUESTIONS:
        q = query(Search(text=question))
        scores = [sum(x*y for x, y in zip(q, v, strict=True)) for v in vectors]
        score = max(scores)
        actual = scores.index(score) if score >= 0.60 else None
        correct += actual == expected
        print(question, f"{score:.3f}", "OK" if actual == expected else "MISS")
    print(f"{correct}/{len(QUESTIONS)}")
    return correct == len(QUESTIONS)


if __name__ == "__main__":
    raise SystemExit(0 if evaluate() else 1)
