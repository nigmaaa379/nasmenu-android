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
    fun email(raw: String): Checked<String> {
        val value = raw.trim().lowercase()
        if (value.length > 254 || !emailPattern.matches(value)) {
            return Checked.Bad(FieldIssue("destination", "Проверьте адрес почты, например name@yandex.ru."))
        }
        return Checked.Ok(value)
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
