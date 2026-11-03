package ru.nasmenu.core.domain

import java.time.Instant

data class FieldIssue(val field: String, val message: String)

/** Результат проверки поля: значение или ошибка для конкретного поля формы. */
sealed interface Checked<out T> {
    data class Ok<T>(val value: T) : Checked<T>
    data class Bad(val issue: FieldIssue) : Checked<Nothing>

    fun valueOrNull(): T? = (this as? Ok<T>)?.value

    /** Значение или `null`, а ошибка (первая для поля) складывается в [issues]. */
    fun collect(issues: MutableMap<String, String>): T? = when (this) {
        is Ok -> value
        is Bad -> {
            issues.putIfAbsent(issue.field, issue.message)
            null
        }
    }
}

/** Проверки форм — те же правила, что у сервера и бота. */
object Validation {
    private val inn10Weights = intArrayOf(2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val inn11Weights = intArrayOf(7, 2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val inn12Weights = intArrayOf(3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8)

    private fun checkDigit(digits: List<Int>, weights: IntArray): Int =
        digits.zip(weights.toList()).sumOf { (d, w) -> d * w } % 11 % 10

    fun isValidInn(inn: String): Boolean {
        if (!inn.all { it in '0'..'9' }) return false
        val digits = inn.map { it - '0' }
        return when (digits.size) {
            10 -> checkDigit(digits, inn10Weights) == digits[9]
            12 -> checkDigit(digits, inn11Weights) == digits[10] && checkDigit(digits, inn12Weights) == digits[11]
            else -> false
        }
    }

    fun inn(raw: String, personOnly: Boolean): Checked<String> {
        val inn = raw.filterNot { it.isWhitespace() }
        if (personOnly && inn.length != 12) {
            return Checked.Bad(FieldIssue("inn", "ИНН самозанятого состоит из 12 цифр."))
        }
        if (!isValidInn(inn)) return Checked.Bad(FieldIssue("inn", "Некорректный ИНН: проверьте цифры."))
        return Checked.Ok(inn)
    }

    private val emailPattern = Regex("^[^@\\s]{1,64}@[^@\\s.]+(\\.[^@\\s.]+)*\\.[^@\\s.]{2,}$")

    /** Почта для входа по коду: без пробелов, в нижнем регистре, как нормализует сервер. */
    fun email(raw: String, field: String = "destination"): Checked<String> {
        val value = raw.trim().lowercase()
        if (value.length > 254 || !emailPattern.matches(value) || ".." in value) {
            return Checked.Bad(FieldIssue(field, "Проверьте адрес почты, например name@yandex.ru."))
        }
        return Checked.Ok(value)
    }

    // --- Реквизиты компании: те же правила, что у сервера (поля `company.<имя>`) ---

    private val accountWeights = intArrayOf(7, 1, 3)

    private fun digitsOnly(raw: String): String = raw.filterNot { it.isWhitespace() || it == '-' }

    private fun accountSum(value: String): Int = value.mapIndexed { i, ch -> (ch - '0') * accountWeights[i % 3] }.sum()

    /** Контрольный ключ счёта (579-П): 3 цифры из БИК + 20 цифр счёта, веса 7-1-3. */
    fun accountKeyOk(bik: String, account: String, corr: Boolean = false): Boolean {
        if (bik.length != 9 || account.length != 20 || !(bik + account).all { it in '0'..'9' }) return false
        val prefix = if (corr) "0" + bik.substring(4, 6) else bik.takeLast(3)
        return accountSum(prefix + account) % 10 == 0
    }

    /** Счёт с верным ключом (9-я цифра) — для демо-данных и тестов. */
    fun withAccountKey(bik: String, account: String, corr: Boolean = false): String {
        val base = account.substring(0, 8) + "0" + account.substring(9)
        val prefix = if (corr) "0" + bik.substring(4, 6) else bik.takeLast(3)
        val key = (10 - accountSum(prefix + base) % 10) % 10 * 7 % 10
        return base.substring(0, 8) + key + base.substring(9)
    }

    private fun bad(field: String, message: String) = Checked.Bad(FieldIssue("company.$field", message))

    fun companyInn(raw: String, individual: Boolean): Checked<String> {
        val inn = digitsOnly(raw)
        if (inn.length != (if (individual) 12 else 10)) {
            return bad("inn", if (individual) "ИНН ИП — 12 цифр." else "ИНН юрлица — 10 цифр.")
        }
        if (!isValidInn(inn)) return bad("inn", "Некорректный ИНН: проверьте цифры.")
        return Checked.Ok(inn)
    }

    fun bik(raw: String): Checked<String> {
        val bik = digitsOnly(raw)
        if (bik.length != 9 || !bik.all { it in '0'..'9' }) return bad("bik", "БИК состоит из 9 цифр.")
        if (!bik.startsWith("04")) return bad("bik", "БИК российского банка начинается с 04.")
        return Checked.Ok(bik)
    }

    fun account(raw: String, bik: String): Checked<String> {
        val account = digitsOnly(raw)
        if (account.length != 20 || !account.all { it in '0'..'9' }) return bad("account", "Расчётный счёт состоит из 20 цифр.")
        if (account.take(3) !in setOf("405", "406", "407", "408")) {
            return bad("account", "Расчётный счёт организации начинается с 405–408.")
        }
        if (!accountKeyOk(bik, account)) return bad("account", "Счёт не сходится с БИК: проверьте цифры счёта и БИК.")
        return Checked.Ok(account)
    }

    fun corrAccount(raw: String, bik: String): Checked<String> {
        val corr = digitsOnly(raw)
        if (corr.length != 20 || !corr.all { it in '0'..'9' } || !corr.startsWith("30101")) {
            return bad("corr_account", "Корр. счёт: 20 цифр, начинается с 30101.")
        }
        if (corr.takeLast(3) != bik.takeLast(3) || !accountKeyOk(bik, corr, corr = true)) {
            return bad("corr_account", "Корр. счёт не сходится с БИК.")
        }
        return Checked.Ok(corr)
    }

    fun isValidOgrn(ogrn: String): Boolean {
        if (!ogrn.all { it in '0'..'9' }) return false
        return when (ogrn.length) {
            13 -> ogrn.substring(0, 12).toLong() % 11 % 10 == (ogrn[12] - '0').toLong()
            15 -> ogrn.substring(0, 14).toLong() % 13 % 10 == (ogrn[14] - '0').toLong()
            else -> false
        }
    }

    fun ogrn(raw: String, individual: Boolean): Checked<String> {
        val ogrn = digitsOnly(raw)
        val (need, title) = if (individual) 15 to "ОГРНИП" else 13 to "ОГРН"
        if (ogrn.length != need || !ogrn.all { it in '0'..'9' }) return bad("ogrn", "$title состоит из $need цифр.")
        if (!isValidOgrn(ogrn)) return bad("ogrn", "Некорректный $title: проверьте цифры.")
        return Checked.Ok(ogrn)
    }

    private val kppPattern = Regex("^\\d{4}[\\dA-Z]{2}\\d{3}$")

    fun kpp(raw: String): Checked<String> {
        val kpp = digitsOnly(raw).uppercase()
        if (!kppPattern.matches(kpp)) return bad("kpp", "КПП состоит из 9 символов, например 910201001.")
        return Checked.Ok(kpp)
    }

    /** Обязательный текст реквизитов: адрес, наименование, должность, доверенность. */
    fun text(raw: String, field: String, label: String, minLength: Int = 2, maxLength: Int = 300): Checked<String> {
        val text = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        val length = text.codePointCount(0, text.length)
        if (length == 0) return bad(field, "Обязательное поле.")
        if (length < minLength) return bad(field, "$label: слишком коротко.")
        if (length > maxLength) return bad(field, "$label: не длиннее $maxLength символов.")
        return Checked.Ok(text)
    }

    fun phone(raw: String): Checked<String> {
        var digits = raw.filter { it in '0'..'9' }
        digits = when {
            digits.length == 11 && (digits[0] == '7' || digits[0] == '8') -> "7" + digits.drop(1)
            digits.length == 10 -> "7$digits"
            else -> return Checked.Bad(FieldIssue("phone", "Номер телефона должен быть российским: +7XXXXXXXXXX."))
        }
        return Checked.Ok("+$digits")
    }

    fun name(raw: String, field: String, label: String = "Имя", maxLength: Int = 100): Checked<String> {
        val name = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        val length = name.codePointCount(0, name.length)
        if (length < 2) return Checked.Bad(FieldIssue(field, "$label: слишком коротко."))
        if (length > maxLength) return Checked.Bad(FieldIssue(field, "$label: не длиннее $maxLength символов."))
        return Checked.Ok(name)
    }

    private const val BANK_ALLOWED = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz" +
        "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдеёжзийклмнопрстуфхцчшщъыьэюя" + " «»\"'().-"

    fun bankName(raw: String): Checked<String> {
        val named = name(raw, field = "payout_bank", label = "Название банка", maxLength = 40)
        val bank = (named as? Checked.Ok)?.value ?: return named
        if (!bank.all { it in BANK_ALLOWED }) {
            return Checked.Bad(FieldIssue("payout_bank", "Название банка: только буквы, цифры, пробелы и дефис."))
        }
        if (bank.count { it.isDigit() } >= 6) {
            return Checked.Bad(FieldIssue("payout_bank", "Не указывайте номер карты или счёта — достаточно названия банка."))
        }
        return Checked.Ok(bank)
    }

    fun birthDate(born: Instant, today: Instant, minAge: Int = 18): Checked<String> {
        val b = MoscowTime.zoned(born).toLocalDate()
        val t = MoscowTime.zoned(today).toLocalDate()
        val hadBirthday = t.monthValue > b.monthValue || (t.monthValue == b.monthValue && t.dayOfMonth >= b.dayOfMonth)
        val age = t.year - b.year - if (hadBirthday) 0 else 1
        if (age > 100 || born > today) return Checked.Bad(FieldIssue("birth_date", "Проверьте дату рождения."))
        if (age < minAge) return Checked.Bad(FieldIssue("birth_date", "Брать смены можно с $minAge лет."))
        return Checked.Ok("%04d-%02d-%02d".format(b.year, b.monthValue, b.dayOfMonth))
    }
}
