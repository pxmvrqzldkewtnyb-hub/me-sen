package com.example.nes

enum class NesButton(val bit: Int, val label: String) {
  A(0, "A"),
  B(1, "B"),
  SELECT(2, "Select"),
  START(3, "Start"),
  UP(4, "Up"),
  DOWN(5, "Down"),
  LEFT(6, "Left"),
  RIGHT(7, "Right");

  val mask: Int
    get() = 1 shl bit
}
