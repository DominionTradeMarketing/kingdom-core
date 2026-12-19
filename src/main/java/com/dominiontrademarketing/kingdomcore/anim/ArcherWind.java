package com.dominiontrademarketing.kingdomcore.anim;

import static java.lang.Math.*;

import org.joml.Matrix4f;

import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Cue;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Kind;
import com.dominiontrademarketing.kingdomcore.anim.ArcherSignal.Phase;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/** Camera-facing strokes. Each profile shares one scrolling feathered mask. */
final class ArcherWind {
    private static final int JADE = 0x20d98b, MINT = 0x83ffd0, SEA = 0x36e8dd, ICE = 0xbffff5;
    private static final int GOLD = 0xffd76a, SUN = 0xffffff, HOT = 0xff9348;
    private static final Vec3 UP = new Vec3(0, 1, 0), X = new Vec3(1, 0, 0), Z = new Vec3(0, 0, 1);
    private final VertexConsumer buffer;
    private final Matrix4f matrix;
    private final Vec3 eye;
    private final int limit;
    private int detail;
    private double clock, widthScale;
    private static final int[] SIGNS = {-1, 1};

    ArcherWind(VertexConsumer buffer, Matrix4f matrix, Vec3 eye, int limit) {
        this.buffer = buffer;
        this.matrix = matrix;
        this.eye = eye;
        this.limit = limit;
    }

    private void begin(Vec3 origin, double tick) {
        double d = eye.distanceToSqr(origin);
        detail = d > 28*28 ? 0 : d > 15*15 ? min(1, limit) : limit;
        clock = tick;
        widthScale = 1.06 + .94 * smooth(d / 92);
    }

    private static double smooth(double f) {
        f = clamp(f, 0, 1);
        return f*f*(3-2*f);
    }

    private static Vec3 side(Vec3 dir) {
        return abs(dir.y) > .99 ? X : dir.cross(UP).normalize();
    }

    private static Vec3 offset(Vec3 p, Vec3 x, Vec3 y, double u, double v) {
        return p.add(x.x*u+y.x*v, x.y*u+y.y*v, x.z*u+y.z*v);
    }

    private static int tint(Kind k) {
        return switch (k) {
            case SNARE, SHOT -> JADE;
            case RAIN, FINISH -> GOLD;
            case BLAST -> HOT;
            case BOUNCE, FAN -> MINT;
            case PIERCE, THROUGH -> ICE;
            default -> SEA;
        };
    }

    void draw(Vec3 pos, Vec3 dir, int hand, float tick, float volley, boolean first) {
        boolean ultimate = volley >= 0;
        double age = ultimate ? volley : tick;
        begin(pos, age);
        Vec3 x = side(dir).scale(hand), y = x.cross(dir).scale(hand);
        double strength = smooth(age / 15);
        double fade = smooth(age / 5) * (ultimate ? 1 - smooth((age-18)/5) : 1);
        double collapse = ultimate ? smooth((age-14)/4) : strength;
        Vec3 core = pos.add(dir.scale(first ? 1.12 : .81)).add(x.scale(first ? (ultimate ? .48 : .51) : .26)).add(0, first ? -.19 : -.13, 0);
        double r = (first ? .20 : .37) * (1 - .72*collapse);
        if (!ultimate && detail > 0 && strength > .24) {
            double focus = (first ? .15 : .29) * (1.25 - .75*strength);
            for (int s : SIGNS)
                arc(core, x, y, focus, age*.18+s*PI/2, 2.36, .034, MINT, strength*.84);
        }
        for (int i = 0; i < 1 + detail; i++) {
            double phase = TAU*i/(1+detail)+age*.28;
            helix(core.add(dir.scale(-.4)), dir, x, y, .4, r, .018, phase, 2.9, i%2 == 0 ? MINT : SEA, .74*fade);
        }
        spark(core, x, y, .046+.067*strength+.012*sin(age*.51), ultimate ? GOLD : ICE, fade);
        if (!ultimate) return;
        if (!first) {
            Vec3 base = pos.add(0,-1.5,0);
            for (int i = 0; i < detail+1; i++) {
                double a = age*.24 + TAU*i/(detail+1);
                arc(base.add(0,.12 + i*.24,0), X, Z, 1.53-1.17*strength, a, 3.9, .079, JADE, .78*fade);
                Vec3 leaf = base.add(cos(a), (.12*age+i*.56)%1.8, sin(a));
                stroke(leaf, leaf.add(-.19*sin(a), .14, .19*cos(a)), .047, 0, MINT, fade);
            }
        }
        double grow = smooth((age-5)/9)*(1-smooth((age-18)/4));
        if (grow <= 0) return;
        double size = (first ? .43 : 1.32) * grow;
        for (int sign : SIGNS) {
            Vec3 last = core;
            for (int j=1; j<=12; j++) {
                double u = j/12.0;
                double sweep = .47*u*u-.14*sin(PI*u)+.064*sin(3*PI*u);
                Vec3 q = offset(core, y, dir, size*sign*u, -size*sweep);
                stroke(last, q, .103*(1-u)+.043, .10*(1-u)+.03, u > .78 ? GOLD : MINT, grow*.89);
                last = q;
            }
            if (!first) {
                stroke(last, core.add(dir.scale(-.66*grow)), .022, .014, GOLD, grow);
                spark(last, x, y, .16*grow, GOLD, grow);
                arc(core, x, y, size*.56, -age*.42+sign*PI/2, 2.56, .074, GOLD, grow*.87);
            }
            arc(core, x, y, size*(.82-.49*collapse), age*.3+sign*PI/2, 2.8, .045, SEA, grow*.7);
        }
    }

    void roll(Vec3 pos, Vec3 velocity, Vec3 facing, double t, boolean first) {
        begin(pos, t);
        Vec3 dir = velocity.multiply(1,0,1).normalize();
        double alpha = smooth(t/2)*(1-smooth((t-6)/9));
        if (first) {
            Vec3 right = side(facing), vertical = right.cross(facing);
            for (int s : SIGNS) {
                Vec3 corner = eye.add(facing.scale(1.1)).add(right.scale(s*.99));
                arc(corner, vertical, right.scale(-s), .34, .15+t*.085, 1.94, .036, ICE, alpha*.48);
            }
            return;
        }
        Vec3 x = side(dir);
        for (int i = 0; i <= detail; i++) {
            Vec3 anchor = pos.add(dir.scale(-.22*i)).add(0, .79, 0);
            arc(anchor, x, UP, .82-i*.07, .53*t+i*2.3, 3.5, .063, i%2==0 ? SEA : ICE, alpha*.69);
        }
    }

    void trail(ArcherFx.Trail trail, float partial) {
        Kind k = trail.launch.kind();
        Vec3 tip = trail.arrow != null && trail.fading == 0 ? trail.arrow.getPosition(partial) : trail.path[0];
        begin(tip, trail.age + partial);
        double alpha = 1-smooth(trail.fading/5.0);
        boolean heavy = k == Kind.FINISH || k == Kind.FULL || k == Kind.BLAST;
        double width = heavy ? .14 : k == Kind.RAIN || k == Kind.VOLLEY ? .076 : .091;
        Vec3 dir = trail.launch.direction(), x = side(dir), y = x.cross(dir);
        int color = tint(k);
        Vec3 last = tip;
        for (int j=0; j<trail.length; j++) {
            Vec3 next = trail.path[j];
            if (next.distanceToSqr(last) < .0001) continue;
            if (next == trail.launch.at() && k != Kind.RAIN && k != Kind.BOUNCE) {
                boolean first = eye.distanceToSqr(next) < .5;
                next = next.add(dir.scale(.75)).add(x.scale(first ? .32 : .25)).add(0,first ? -.135 : -.07,0);
            }
            double f = 1-j/6.0;
            stroke(last, next, width*f, width*max(0,f-.2), color, alpha*f);
            if (detail > 0) stroke(last, next, width*f*.42, 0, ICE, alpha*f*.94);
            if (detail > 1 && j == 0 && k == Kind.VOLLEY) {
                helix(last, next.subtract(last), x, y, 1, .04, .26, trail.launch.id()*2.4, 3.3, MINT, alpha*.82);
            }
            if (detail > 0 && j < 2 && (heavy || k == Kind.FAN || k == Kind.SNARE)) {
                int strands = k == Kind.FINISH ? 3 : 1;
                for (int s=0; s<strands; s++) helix(last, next.subtract(last), x, y, 1,
                        .04, .11+.085*s, clock*.38+s*TAU/strands+j*4, 4, s==0 ? color : MINT, alpha*f*.78);
            }
            last = next;
        }
        if (detail > 0 && trail.fading == 0 && eye.distanceToSqr(tip) > .62) {
            spark(tip, x, y, heavy ? .19 : .095, color, .83);
            if (k == Kind.RAIN || k == Kind.FAN || heavy) {
                for (int s=-1;s<=1;s+=2)
                    stroke(tip, offset(tip, dir, x, -.34, .09*s), .022, .008, ICE, alpha);
            }
        }
    }

    void pulse(Cue cue, double f) {
        if (f < 0 || f >= 1) return;
        Kind k = cue.kind();
        Vec3 p = cue.at(), dir = cue.direction();
        begin(p, f*10);
        Vec3 x = side(dir), y = x.cross(dir);
        double fade = 1-smooth(f);
        if (cue.phase() != Phase.START || k == Kind.THROUGH) {
            impact(p, dir, x, y, k, f, fade);
        } else if (k == Kind.CANOPY) {
            double a = f*TAU*2;
            double envelope = smooth(f*14) * (1 - smooth((f-.82)/.18));
            double beat = (f * 6.1) % 1;
            Vec3 top = p.add(0, 11.7, 0);
            if (detail > 0) {
                arc(top, X, Z, 1.1+3.32*sqrt(beat), -a, 5.77, .19, ICE, envelope*(1-beat));
                for (int j=0; j<3; j++) {
                    double phase = TAU*j/3-a*.4;
                    helix(p.add(0,.15,0), UP, X, Z, 2.46, 4.12, 3.68, phase, 1.52, MINT, envelope*.58);
                }
            }
            for (int i=0; i<2+detail; i++) {
                double phase = a+i*TAU/(2+detail);
                double r = 4.3 + .36*sin(3*a+i);
                arc(top.add(0,.34*i,0), X, Z, r, phase, 3.9, .28, i==0 ? GOLD : MINT, envelope);
                arc(p.add(0,.12,0), X, Z, 4+.18*sin(a*3), -phase, 2.55, .095, SEA, fade*.76);
                if (detail > 0) {
                    Vec3 nock = top.add(3*cos(phase),.42,3*sin(phase));
                    stroke(nock, nock.add(0,-1.42,0), .013, .083, GOLD, envelope*.85);
                }
            }
            if (detail > 0) helix(top, UP, X, Z, 2.14, 5, .8, -a, TAU*1.7, JADE, envelope*.81);
        } else if (k == Kind.PIERCE) {
            Vec3 start = p.add(dir.scale(.78)).add(x.scale(.22)).add(0,-.22,0);
            Vec3 end = p.add(dir.scale(30));
            stroke(start, end, .128*fade, .041*fade, JADE, fade);
            stroke(start, end, .048*fade, .016, SUN, fade);
            for (int i=0;i<3+detail;i++) {
                double u = f - .058*i;
                if (u > 0) arc(p.add(dir.scale(2+i*5)), x, y, .24+sqrt(u)*.97, i+u*5, 5.88, .085, ICE, fade);
            }
        } else if (k != Kind.RAIN) {
            Vec3 at = p.add(dir.scale(1.05 + f*1.5));
            boolean heavy = k == Kind.FINISH || k == Kind.FULL;
            boolean first = eye.distanceToSqr(p) < .55;
            double radius = (.24+sqrt(f)*.65)*(heavy ? 1.32 : k == Kind.VOLLEY ? .58 : 1);
            if (k == Kind.VOLLEY && first) {
                at = at.add(x.scale(.52)).add(0,-.16,0);
                radius *= .53;
                fade *= .43;
            }
            if (k == Kind.FINISH) {
                for (int j=1; j<=2; j++) {
                    Vec3 forward = at.add(dir.scale(j*1.72));
                    arc(forward, x, y, radius*(1+j*.33), -clock*.37+j*2, 5.4, .117, j==1 ? MINT : GOLD, fade);
                    helix(forward, dir, x, y, 1.7, radius, .076, .72*clock + j*PI, PI*1.8, ICE, fade*.75);
                }
            }
            arc(at, x, y, radius, clock*.48, 5.1, .076, tint(k), fade*.88);
            if (k == Kind.FAN) {
                Vec3 mid = dir.yRot((float) (-8*PI/180));
                arc(p, mid, side(mid), 1.4 + 4.2*sqrt(f), -.29, .58, .098, MINT, fade);
            }
            if (heavy || k == Kind.BLAST)
                helix(at, dir, x, y, 2.3, radius, .12, clock*.61, TAU, MINT, fade);
        }
    }

    private void impact(Vec3 p, Vec3 dir, Vec3 x, Vec3 y, Kind k, double f, double fade) {
        Vec3 c = p.subtract(dir.scale(.08));
        int color = tint(k);
        double reach = switch (k) {
            case BLAST -> 3.5;
            case FINISH -> 2.3;
            case FULL, THROUGH -> 1.35;
            case RAIN, VOLLEY -> .57;
            default -> .87;
        };
        double radius = reach*(1-pow(1-f,3));
        arc(c, x, y, radius, 4*f, 5.85, .081*fade, color, fade);
        if (k == Kind.SNARE) {
            for (int j=0; j<5; j++) {
                double angle = j*TAU/5 + f;
                Vec3 leaf = c.add(.78*cos(angle), (j%3)*.37-.23, .78*sin(angle));
                Vec3 end = leaf.add(.32*cos(angle), .49, .32*sin(angle));
                stroke(leaf, leaf.lerp(end,.52), 0, .085, JADE, fade);
                stroke(leaf.lerp(end,.52), end, .085, 0, MINT, fade);
            }
            for (int i=0; i<2; i++)
                helix(p.add(0,-.64,0), UP, X, Z, 1.63, .78, .32, i*PI+f*5, 7.2, i==0 ? JADE : MINT, fade);
        }
        if (k == Kind.FINISH || k == Kind.BLAST) {
            arc(c, X, Z, radius, -f*8, 6, .19*fade, color, fade);
            helix(c, dir, x, y, -1.8*f, radius, radius*.21, 9*f, TAU*1.45, k==Kind.FINISH ? MINT : GOLD, fade);
        }
        if (detail == 0) return;
        int n = k == Kind.RAIN || k == Kind.VOLLEY ? 4 : 5+detail*3;
        for (int i=0; i<n; i++) {
            double a = i*2.4, r = radius*(.48+.53*abs(sin(i*4.4)));
            Vec3 tip = offset(c, x, y, cos(a)*r, sin(a)*r).add(dir.scale(-.65*f)).add(0, .29*sin(PI*f), 0);
            stroke(tip, tip.lerp(c,.44*fade), .052*fade, 0, i%3==0 ? ICE : color, fade);
            if (i%3==1 && detail > 1) spark(tip,x,y,.092*fade,ICE,sin(PI*f));
        }
    }

    private void spark(Vec3 p, Vec3 x, Vec3 y, double size, int color, double a) {
        stroke(p.add(x.scale(-size)),p.add(x.scale(size)),size*.27,size*.27,color,a);
        stroke(p.add(y.scale(-size)),p.add(y.scale(size)),size*.25,size*.25,SUN,a);
    }

    private void arc(Vec3 p, Vec3 x, Vec3 y, double r, double phase, double span, double width, int color, double alpha) {
        curve(p, Vec3.ZERO, x, y, r, r, phase, span, width, color, alpha);
    }

    private void helix(Vec3 p, Vec3 axis, Vec3 x, Vec3 y, double h, double r0, double r1,
                       double phase, double span, int color, double alpha) {
        curve(p, axis.scale(h), x, y, r0, r1, phase, span, .069 + .03*min(4,r0), color, alpha);
    }

    private void curve(Vec3 p, Vec3 shift, Vec3 x, Vec3 y, double r0, double r1,
                       double phase, double span, double width, int color, double alpha) {
        if (alpha < .015) return;
        int count = max(5, (int) (span*(2+detail)));
        Vec3 prev = offset(p,x,y,r0*cos(phase),r0*sin(phase));
        double last = 0;
        for (int i=1; i<=count; i++) {
            double f = (double)i/count, a = phase+span*f, r = r0+(r1-r0)*f;
            Vec3 next = offset(p.add(shift.scale(f)),x,y,r*cos(a),r*sin(a));
            double w = width*sin(PI*f);
            stroke(prev,next,last,w,color,alpha);
            last = w;
            prev = next;
        }
    }

    private void stroke(Vec3 a, Vec3 b, double wa, double wb, int color, double opacity) {
        if (opacity < .012) return;
        double x=a.x-eye.x, y=a.y-eye.y, z=a.z-eye.z;
        double u=b.x-eye.x, v=b.y-eye.y, w=b.z-eye.z;
        if (x*x+y*y+z*z < .085 || u*u+v*v+w*w < .085) return;
        double nx=v*z-w*y, ny=w*x-u*z, nz=u*y-v*x;
        double norm = sqrt(nx*nx+ny*ny+nz*nz);
        if (norm < 1e-7) return;
        double m=widthScale/norm;
        float s = (float) ((clock*.11 + (a.x+a.y+a.z)*.38) % 1);
        int argb = color | (int) (255*opacity) << 24;
        vertex(x,y,z,nx,ny,nz,-wa*m,argb,s,0);
        vertex(u,v,w,nx,ny,nz,-wb*m,argb,s+.46f,0);
        vertex(u,v,w,nx,ny,nz,wb*m,argb,s+.46f,1);
        vertex(x,y,z,nx,ny,nz,wa*m,argb,s,1);
    }

    private void vertex(double x,double y,double z,double nx,double ny,double nz,double width,int argb,float u,float v) {
        buffer.addVertex(matrix,(float)(x+nx*width),(float)(y+ny*width),(float)(z+nz*width))
                .setColor(argb).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(0,1,0);
    }
}
