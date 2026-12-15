package com.maraberto.beaches.application;

import com.maraberto.beaches.api.BeachWeatherResponse.CurrentWeather;
import com.maraberto.beaches.api.BeachWeatherResponse.WeatherForecastSlot;
import java.util.List;

/** Dados normalizados retornados por um provedor de clima antes de entrar em cache. */
public record WeatherSnapshot(
        CurrentWeather current,
        List<WeatherForecastSlot> forecast) {}
