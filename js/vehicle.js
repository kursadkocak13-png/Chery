/* Araç simülasyonu: hız, devir, 7 ileri DCT vites, yakıt, motor sıcaklığı, sinyaller.
 * Gerçek araçta bu değerler CAN-bus / OBD-II üzerinden gelir; burada klavye,
 * dokunmatik butonlar veya demo modu ile üretilir. */
(function () {
  'use strict';

  // 7 ileri DCT için yaklaşık devir / (km/h) oranları
  const RATIOS = [0, 140, 85, 58, 43, 34, 28, 23];
  const MODES = {
    ECO:    { accel: 2.4, shiftUp: 2200, color: '#3ddc97' },
    NORMAL: { accel: 3.2, shiftUp: 2800, color: '#35b8ff' },
    SPORT:  { accel: 4.4, shiftUp: 4600, color: '#ff4d5e' },
  };
  const TANK_LITERS = 51;

  class Vehicle {
    constructor() {
      this.speed = 0;          // km/h
      this.rpm = 0;
      this.gear = 'P';         // P R N D
      this.gearNum = 1;        // D içindeki gerçek vites
      this.mode = 'NORMAL';
      this.throttle = 0;       // 0..1
      this.brake = 0;          // 0..1
      this.fuel = 0.68;        // 0..1
      this.coolant = 38;       // °C
      this.odo = 12457.3;      // km
      this.trip = 0;           // km
      this.tripFuel = 0;       // litre
      this.outsideTemp = 14;
      this.leftSignal = false;
      this.rightSignal = false;
      this.hazard = false;
      this.highBeam = false;
      this.lowBeam = true;
      this.seatbelt = true;
      this.engineOn = true;
      this.demo = false;
      this.external = false;   // true: hız/devir/sıcaklık OBD-II'den geliyor
      this.obd = {};           // son OBD değerleri
      this._demoT = 0;
      this._blinkT = 0;
    }

    get modeInfo() { return MODES[this.mode]; }
    get blinkOn() { return (this._blinkT % 0.8) < 0.4; }
    get rangeKm() {
      const avg = this.avgConsumption || 7.4;
      return Math.max(0, Math.round((this.fuel * TANK_LITERS) / avg * 100));
    }
    get avgConsumption() {
      return this.trip > 0.2 ? (this.tripFuel / this.trip) * 100 : 0;
    }

    setGear(g) {
      if (!['P', 'R', 'N', 'D'].includes(g)) return;
      // Vites değişimi sadece düşük hızda (P/R için durmuş olmalı)
      if ((g === 'P' || g === 'R') && this.speed > 3) return;
      if (this.gear === 'R' && g === 'D' && this.speed > 3) return;
      this.gear = g;
      if (g === 'D') this.gearNum = 1;
    }

    cycleMode() {
      const keys = Object.keys(MODES);
      this.mode = keys[(keys.indexOf(this.mode) + 1) % keys.length];
    }

    /** OBD-II'den gelen değeri uygular. */
    applyObd(key, val) {
      this.obd[key] = val;
      if (key === 'speed') this.speed = val;
      else if (key === 'rpm') this.rpm = val;
      else if (key === 'coolant') this.coolant = val;
      else if (key === 'fuel') this.fuel = val;
      else if (key === 'ambient') this.outsideTemp = Math.round(val);
    }

    /** Gerçek veride vites numarası: devir/hız oranına en yakın vites. */
    _inferGear() {
      if (this.speed < 5 || this.rpm < 500) return;
      const r = this.rpm / this.speed;
      let best = 1, err = Infinity;
      for (let g = 1; g < RATIOS.length; g++) {
        const e = Math.abs(Math.log(r / RATIOS[g]));
        if (e < err) { err = e; best = g; }
      }
      this.gearNum = best;
      if (this.gear === 'P' || this.gear === 'N') this.gear = 'D';
    }

    _updateExternal(dt) {
      this._inferGear();
      const km = (this.speed / 3600) * dt;
      this.odo += km;
      this.trip += km;
      // MAF varsa gerçek tüketim (benzin: 14.7 AFR, 745 g/L), yoksa devirden tahmin
      const lph = this.obd.maf != null ? (this.obd.maf * 3600) / (14.7 * 745)
        : 0.6 + (this.rpm / 1000) * 0.9 * 0.5;
      this.tripFuel += (lph / 3600) * dt;
    }

    toggleLeft()  { this.leftSignal = !this.leftSignal; if (this.leftSignal) this.rightSignal = false; }
    toggleRight() { this.rightSignal = !this.rightSignal; if (this.rightSignal) this.leftSignal = false; }

    _runDemo(dt) {
      this._demoT += dt;
      const t = this._demoT % 60;
      if (this.gear !== 'D') this.setGear('D');
      if (t < 14) { this.throttle = 0.85; this.brake = 0; }
      else if (t < 26) { this.throttle = 0.35; this.brake = 0; }
      else if (t < 32) { this.throttle = 0; this.brake = 0; }
      else if (t < 44) { this.throttle = 1; this.brake = 0; }
      else if (t < 52) { this.throttle = 0; this.brake = 0.6; }
      else { this.throttle = 0; this.brake = 1; }
      this.leftSignal = t > 26 && t < 31;
    }

    update(dt) {
      dt = Math.min(dt, 0.1);
      this._blinkT += dt;
      if (this.external) { this._updateExternal(dt); return; }
      if (this.demo) this._runDemo(dt);

      const m = this.modeInfo;
      let accel = 0; // m/s²
      const moving = this.gear === 'D' || this.gear === 'R';
      const vmax = this.gear === 'R' ? 25 : 210;

      if (moving && this.engineOn) {
        accel += this.throttle * m.accel * Math.max(0, 1 - this.speed / vmax);
        // Sürünme (creep) etkisi
        if (this.throttle === 0 && this.brake === 0 && this.speed < 7) accel += 0.6;
      }
      accel -= 0.25 + this.speed * 0.004;      // sürtünme + aerodinamik
      accel -= this.brake * 8.5;
      if (this.gear === 'P') accel -= 20;

      this.speed = Math.max(0, Math.min(vmax, this.speed + accel * 3.6 * dt));

      // Vites mantığı (DCT)
      let target;
      if (this.gear === 'D') {
        let rpm = this.speed * RATIOS[this.gearNum];
        const shiftUp = m.shiftUp + this.throttle * 1200;
        if (rpm > shiftUp && this.gearNum < 7) this.gearNum++;
        else if (rpm < 1250 && this.gearNum > 1) this.gearNum--;
        target = Math.max(800 + this.throttle * 400, this.speed * RATIOS[this.gearNum]);
      } else if (this.gear === 'R') {
        target = Math.max(800, this.speed * 150);
      } else {
        target = 800 + this.throttle * 5200; // boşta gazlama
      }
      if (!this.engineOn) target = 0;
      // Devir ibresi yumuşak geçiş
      this.rpm += (target - this.rpm) * Math.min(1, dt * 8);

      // Kilometre, yakıt
      const km = (this.speed / 3600) * dt;
      this.odo += km;
      this.trip += km;
      const lph = this.engineOn ? 0.6 + (this.rpm / 1000) * 0.9 * (0.3 + this.throttle) : 0;
      const liters = (lph / 3600) * dt;
      this.tripFuel += liters;
      this.fuel = Math.max(0, this.fuel - liters / TANK_LITERS);

      // Motor ısınması
      const targetTemp = this.engineOn ? 90 : this.outsideTemp;
      this.coolant += (targetTemp - this.coolant) * dt * 0.03;
    }
  }

  Vehicle.MODES = MODES;
  window.Vehicle = Vehicle;
})();
