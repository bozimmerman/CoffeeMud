package com.planet_ink.coffee_mud.Tests;

import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.CMath.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.core.exceptions.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;
import com.planet_ink.coffee_mud.WebMacros.interfaces.*;
import com.planet_ink.coffee_web.http.HTTPMethod;
import com.planet_ink.coffee_web.http.MultiPartData;
import com.planet_ink.coffee_web.interfaces.HTTPRequest;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.*;
import java.text.*;
import java.util.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.AbilityParameters.AbilityParmEditor;

/*
Copyright 2026-2026 Bo Zimmerman

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/
public class Validmisctext extends StdTest
{
	private static class PromptCaptureHandler implements java.lang.reflect.InvocationHandler
	{
		private final StringBuilder output = new StringBuilder();
		private MOB mob = null;

		public String output()
		{
			return output.toString();
		}

		private void printArg(final Object[] args)
		{
			if(args != null)
			{
				for(int i = args.length - 1; i >= 0; i--)
				{
					if(args[i] instanceof String)
					{
						output.append((String)args[i]);
						break;
					}
					if(args[i] instanceof char[])
					{
						output.append(new String((char[])args[i]));
						break;
					}
				}
			}
		}

		@Override
		public Object invoke(final Object proxy, final Method method, final Object[] args)
		{
			final String name = method.getName();
			if(name.equals("toString"))
				return "";
			if(name.equals("hashCode"))
				return Integer.valueOf(System.identityHashCode(proxy));
			if(name.equals("equals"))
				return Boolean.valueOf(proxy == args[0]);
			if(name.equals("mob"))
				return mob;
			if(name.equals("setMob"))
			{
				if((args != null)&&(args.length > 0)&&(args[0] instanceof MOB))
					mob = (MOB)args[0];
				return null;
			}
			if(name.equals("isStopped")||name.equals("isFake"))
				return Boolean.FALSE;
			if(name.equals("blockingIn")||name.equals("readlineContinue"))
				return "";
			if(name.equals("prompt") && args!=null)
			{
				if((args.length == 1)&&(args[0] instanceof Session.InputCallback))
				{
					final Session.InputCallback cb = (Session.InputCallback)args[0];
					cb.showPrompt();
					cb.setInput("");
					cb.callBack();
					return null;
				}
				printArg(args==null?new Object[0]:new Object[]{args[0]});
				if((args.length >= 2)&&(args[1] instanceof String))
					return args[1];
				return "";
			}
			if(name.equals("choose") && args != null)
			{
				printArg(new Object[]{args[0]});
				if((args.length >= 3)&&(args[2] instanceof String))
					return args[2];
				return "";
			}
			if(name.equals("confirm"))
			{
				if((args != null)&&(args.length >= 2)&&(args[1] instanceof String))
				{
					final String def = (String)args[1];
					final String mapped = def.toUpperCase().startsWith("T") ? "Y" : def;
					return Boolean.valueOf("Y".equals(mapped));
				}
				return Boolean.FALSE;
			}
			if(method.getReturnType() == void.class)
			{
				printArg(args);
				return null;
			}
			final Class<?> rt = method.getReturnType();
			if(rt == boolean.class)
				return Boolean.FALSE;
			if(rt == char.class)
				return Character.valueOf(' ');
			if((rt == byte.class)||(rt == short.class)||(rt == int.class))
				return Integer.valueOf(0);
			if(rt == long.class)
				return Long.valueOf(0L);
			if(rt == float.class)
				return Float.valueOf(0f);
			if(rt == double.class)
				return Double.valueOf(0.0);
			if(rt == String.class)
				return "";
			return null;
		}
	}

	private String capturePrompt(final AbilityParmEditor cachedEditor, final String promptOverride)
		throws java.io.IOException
	{
		final AbilityParmEditor editor;
		if(promptOverride == null)
			editor = cachedEditor;
		else
		{
			editor = cachedEditor.copyOf();
			editor.setPrompt(promptOverride);
		}
		final MOB promptMob = CMClass.getFactoryMOB();
		final PromptCaptureHandler handler = new PromptCaptureHandler();
		final Session session = (Session)java.lang.reflect.Proxy.newProxyInstance(Session.class.getClassLoader(),
			new Class<?>[]{Session.class}, handler);
		session.setMob(promptMob);
		promptMob.setSession(session);
		try
		{
			editor.commandLinePrompt(promptMob,"",new int[]{0},0);
			return handler.output();
		}
		finally
		{
			promptMob.setSession(null);
		}
	}

	@Override
	public String ID()
	{
		return "Validmisctext";
	}

	@Override
	public String[] getTestGroups()
	{
		return new String[] { "all" };
	}

	private static final String[][] MISC_TESTS = {
		{"abc", "abc", "!abd", "ABC", "  abc  ", "!"},
		{"[STRING]", "Bob ", "foo;bar", "!"},
		{"[STRING] [STRING]", "foo bar ", "foo  bar"},
		{"(abc)", "abc", ""},
		{"(abc)def", "def", "abcdef"},
		{"(a/b)", "a", "b", "!c"},
		{"a...", "aaa"},
		{"[STRING];...", "foo;;;"},
		{"\\[test\\]", "[test]"},
		{"KEY=[STRING]", "KEY=something "},
		{"[STRING](;[STRING])...", "foo", "foo;bar;baz"},
		{"(A)(B)(C)", "AC"},
		{"", ""},
		{"[file]...", "!"},
		{"[;]", ";", "!bob", "!bob;", "!;bob"},
		{"[;/-]", ";", "-", "!bob", "!;;"},
		{"[;/-]x", ";x", "-x", "!bx", "!x;"},
		{"[BOB(prompt=x/colh=y)]", "!anything"},
		{"[FREQUENCY]", "15", "!notanumber"},
		{"[STRING...]", "foo bar", "!"},
		{"[STRING...]tail", "foo bartail", "!tail"},
		{"[STRING...] tail", "!foo bar tail", "foo tail"},
		{"[STRING...]\\[x\\]", "foo [x]"},
		{"[STRING...]b", "a\\b"},
		{"[STRING...]...", "!foo"},
		{"([STRING...]) tail", "!foo tail"},
		{"[NUMBER]", "!notanumber", "15", "-5", "!-x", "!+5", "!5.5", "!"},
		{"[ONEWORD...]", "!hello world"},
		{"[STRING...]", "hello world"},
		{"[NUMBER_PAIR...]", "5,7", "!5,x"},
		{"[CHOICES(choices=FIRE,ICE)]", "FIRE", "!WATER"},
		{"[CHOICES]", "!FIRE"},
		{"[NUMBER_PAIR]", "5"},
		{"[CHOICES(choices=FIRE,ICE]", "!FIRE"},
		{"[CHOICES(choices)]", "!FIRE"},
		{"[MULTICHOICES(choices=FIRE,ICE)]", "FIRE", "3", "!WATER"},
		{"[CHOICES(choices=FIRE/choices=ICE)]", "!FIRE"},
		{"NM=(\")[STRING(prompt=Name/colh=Player)...](\")", "NM=Bob", "NM=\"Bob The Builder\"",
			"!NM=\"Bob The Builder", "NM=\"Bob \\\"The\\\" Builder\""},
		{"NM=(\")[STRING(prompt=Name/colh=Player)...](\")z", "NM=\"Bob The\"z", "NM=Bob z"},
		{"N=(\")[NUMBER(prompt=N/colh=N)...](\")", "!N=\"notanumber\"", "N=\"15\""},
		{"NM=(\")[STRING(prompt=Name/colh=Player)...](\") ;TELEPORT=[CONFIRM(prompt=Teleport/colh="
			+ "Teleport)]", "NM=\"Bob The Builder\" ;TELEPORT=true"},
		{"([STRING(prompt=Hated group/colh=Group)]=(\")[ZAPPERMASK(prompt=Mask/colh=Mask)...](\"))...",
			"KEY1=\"-NAME Bob\" KEY2=\"-RACE ROCK\""},
		{"FILENAME=(\")[STRING(prompt=Filename/colh=File)...](\") ISRECORDER=[CONFIRM(prompt=Is recorder/"
			+ "colh=Recorder)] TRIGGERTIME=[NUMBER(prompt=Trigger time/colh=Trigger)] MINLEVEL="
			+ "[NUMBER(prompt=Min level/colh=Min level)] (BY=[STRING(prompt=By/colh=By)])/(PLAYERS=(\")"
			+ "[STRING(prompt=Players/colh=Players)...](\"))", "FILENAME=\"::/resources/crecordings/\" "
			+ "ISRECORDER=true TRIGGERTIME=0 MINLEVEL=10 PLAYERS=\"bob smith\""},
		{"([CHECK(name=UNINVOKABLE/prompt=Uninvokable/colh=Uninvokable)])", "UNINVOKABLE", ""},
		{"[CHECK(name=UNINVOKABLE/prompt=Uninvokable/colh=Uninvokable)]", "!true", "!false",
			"!SOMETHINGELSE"},
		{"[STRING]..,", "foo", "foo,bar,baz", "!foo,", "!,foo", "!", "!foo,bar,"},
		{"[STRING]..;", "foo;bar"},
		{"[STRING]..|", "foo|bar"},
		{"[STRING]../", "!foo/bar"},
		{"[STRING(prompt=Hated group/colh=Group)]..,", "elf,dwarf,orc"},
		{"([STRING])..;", "!foo;", "foo;bar", ""},
		{"Druid_ShapeShift", "3", "[FILE=skills/shapeshift.txt]3", "[Cat];NAME=cat;3", "ATTADJ=0.7;3",
			"SHAPES=Rat,Beaver;3", "RACES=Rat,Beaver;3", "[RODENT FORM];NAME=Rodent form;ATTADJ=0.7;DMGADJ="
			+ "0.4;ARMADJ=1.0;SPEEDADJ=0.2;SHAPES=Rat,Beaver,Dire Rat;RACES=Rat,Beaver;3",
			"[Cat];NAME=cat;[Wolf];NAME=wolf;3",
			"[FILE=/skills/myshapes.txt]"},
		{"[STRING...]/tail", "!foo/tail"},
		{"(NAME=[STRING(prompt=X/colh=X)...])..;", "!NAME=foo bar;"},
		{"[STRING..;]", "foo bar", "!foo bar;"},
		{"(NAME=[STRING..;])..;", "NAME=foo bar;NAME=baz"},
		{"[DECIMAL..;]", "0.7"},
		{"([STRING..,])..,", "foo,bar"},
		{"[DECIMAL]", "0.7", "-2.5", "!1.2.3"},
		{"[NUMBER]-[NUMBER]", "5-10"},
		{"(LEVEL=(+/-)[NUMBER])", "LEVEL=-5"},
		{"[STRING]", "a.b"},
		{"([STRING]/[NUMBER])%", "50%"},
		{"(A [STRING]);", "A foo;"},
		{"X=[STRINGORNULL]y", "!X=y"},
		{"[STRING](X);", "ab;"},
		{"[STRING](\");", "ab;"},
		{"(a/b/c)...", "a", "b", "a b"},
		{"(a/b/c...)", "c c"},
		{"((a/b/c))...", "a b"},
		{"[STRING]?", "foo?", "!foo"},
		{"aa bb/cc dd", "aa bb dd", "aa cc dd", "!cc dd"},
		{"aa/bb cc/dd", "bb cc", "aa", "!aa dd"},
		{"(ab)...", "abab", "", "!aba"},
		{"((a)bc)", "abc", "bc", ""},
		{"   ", "anything"},
		{"[NUMBER..;];", "123;"},
		{"[NUMBERORNULL]", "5", "!", "!x"},
		{"[NUMBER..;]", "!abc;def"},
		{"[STRING", "!foo"},
		{"(abc", "!abc"},
		{"[]", "!foo"},
		{"()", "!"},
		{"...", "!foo"},
		{"(a//b)", "!a"},
		{"(a/)", "!a"},
		{"((TIME=[NUMBER])/(LEVEL=[NUMBER]))...", "TIME=1 LEVEL=2", "LEVEL=2 TIME=1", "TIME=1 TIME=2"},
		{"(([NUMBER])/([ONEWORD]))...", "5 hello 6"},
		{"(((a/b)/c)/(d))...", "a d b"},
		{"((TIME=[NUMBER] LEVEL=[NUMBER])/(INTERVAL=[NUMBER]))...",
			"TIME=1 LEVEL=2 INTERVAL=3 TIME=4 LEVEL=5"},
		{"((TIME=[NUMBER])/(LEVEL=[NUMBER])...)", "LEVEL=2 LEVEL=3", "!TIME=1 LEVEL=2"},
		{"Immunities", "FIRE ALL COLD", "", "!FIRE BOGUSXYZ", "COLD Spell_Fireball", "FIRE Aggressive",
			"FIRE GAS JUSTICE SPELL_FEAR"},
		{"Gait", "ARRIVE=\"waddles in\" LEAVE=\"waddles\" STATE=\"waddling\"",
			"ARRIVE=waddling LEAVE=waddles STATE=waddling", "!ARRIVE=\"waddles in\" FOO=1",
			"ARRIVE=\"arrives\" leave=\"leaves\" state=\"walking\""},
		{"Injury", "7:torso:10;5:left arm:20;", "3:left arm:10", "", "!99:torso:10", "!3:torso",
			"!3:klsjdfkasjhdf:10",
			"1:left finger:23"},
		{"InstanceArea", "ID=MyArea DURATION=10", "DESCRIPTION=\"a dark cave\" DURATION=10",
			"ALIGNMENT=5", "DEFAULT_NEW", "", "!BOGUSKEY=x", "!DURATION", "!NOSUCHTYPE",
			"Triumph",
			"ID=ANYTHING",
			"LIKE=Triumph AREAMATCH=Midgaard"},
		{"Milkable", "DRINK=true ON=true PERDAY=500 TYPE=MILK", "TYPE=MILK DRINK=true", "PERDAY=500", "",
			"!BOGUSKEY=x", "!DRINK=yes", "!TYPE=BOGUSXYZ", "!PERDAY",
			"drink=true on=true perday=10000 type=milk"},
		{"PresenceReaction", "Spell_Fireball=damage", "Aggressive=zone~~Spell_Fireball=damage",
			"Spell_Fireball=damage~~Aggressive=zone", "Mood=aggressive posture", "+Aggressive=zone", "",
			"=warriorbob~~mood=happy~~aggressive=~~mudchat=elf~~",
			"!BOGUSNAME=x", "!NOEQUALS", "!Aggressive"},
		{"QuestBound", "*", "*;*", "*;", "", "BOGUSXYZ", "!;", "!Q1;;Q2"},
		{"Regeneration", "HITS=5/3", "MANA=4", "MANA=4 HITS=5/3", "HITS=5/3 MANA=4", "HITS=+5",
			"HITS=-5", "+MAGIC HITS=5", "HITS=5 +MAGIC", "+LEVEL10 MANA=4 HITS=5", "+LEVEL10 MANA=4",
			"+SLASHING HITS=5/3", "", "!BOGUS=5", "!HITS", "!HITS=x", "!+BOGUS", "!+LEVEL",
			"+MAGIC +SILVER +LEVEL5",
			"+BASHING +PIERCING"},
		{"Branding", "PRICE=5 OWNER=\"Bob\"", "OWNER=\"Bob\" PRICE=5", "!PRICE"},
		{"Loyalty", "NAME=\"Bob\" TELEPORT=true", "TELEPORT=true NAME=\"Bob\"", "!BOGUS=1",
			"NAME=Bob TELEPORT=false"},
		{"Encrypto", "LROT=1 WROT=2 LVL=3", "LVL=3 WROT=2 LROT=1", "!BOGUS=1"},
		{"SelfInvesting", "LASTUSE=100 BANKED=1.5", "BANKED=1.5 LASTUSE=100", "!BOGUS=1"},
		{"Archon_CRecord", "FILENAME=rec ISRECORDER=true", "ISRECORDER=true FILENAME=rec", "!BOGUS=1"},
		{"Burning", "PERMANENT NOSPREAD", "NOSPREAD PERMANENT", "!BOGUS"},
		{"Dragonbreath", "f LESSER", "f", "!x"},
		{"Prop_Hidden", "UNLOCATABLE BUBBLES", "BUBBLES UNLOCATABLE", "!BOGUS",
			"unlocatable"},
		{"Prop_ReqNoMOB", "NOFOLLOW NOSNEAK", "NOSNEAK NOFOLLOW", "!BOGUS",
			"nosneak"},
		{"Prop_RoomUnmappable", "MAPOK NOEXPLORE", "NOEXPLORE MAPOK", "!BOGUS",
			"NOEXPLORE"},
		{"Prop_NoSummon", "ALLOWNONAGGR MAGICONLY", "MAGICONLY ALLOWNONAGGR", "!BOGUS"},
		{"Prop_NoChannel", "GOSSIP;SENDOK", "SENDOK;GOSSIP", "!BOGUSXYZ;SENDOK",
			"SENDOK;GOSSIP;CHAT",
			"GOSSIP;QUIET"},
		{"Prop_LimitedItems", "5", "5;ID=grp", "!x",
			"3"},
		{"Scarring", "TORSO;ARM", "ARM;TORSO", "left arm;RIGHT LEG;HEAD", "HEAD;RIGHT LEG;left arm",
			"LEFT EYEBROW;HEAD;face", "face;HEAD;LEFT EYEBROW", "HEAD;TORSO;", "", "!BOGUS", "!;",
			"!TORSO;;ARM", "FINGER", "!+TORSO"},
		{"ScriptLater", "<SCRIPTS><SCRIPT INVOKER=\"Zac\" CLOCK=\"2026/10/31/14 Example Area\">wave</"
			+ "SCRIPT><SCRIPT TICKS=\"5\">say hi</SCRIPT></SCRIPTS>", "<SCRIPTS><SCRIPT TICKS=\"5\">say hi</"
			+ "SCRIPT><SCRIPT INVOKER=\"Zac\" CLOCK=\"2026/10/31/14 Example Area\">wave</SCRIPT></SCRIPTS>",
			"<SCRIPTS><SCRIPT TIME=\"1234567890123\">bow</SCRIPT></SCRIPTS>",
			"<SCRIPTS><SCRIPT CLOCK=\"10/31/2026 14h\">nod</SCRIPT></SCRIPTS>", "<SCRIPTS></SCRIPTS>",
			"!BOGUS", "!<SCRIPTS><SCRIPT>wave</SCRIPT></SCRIPTS>",
			"!<SCRIPTS><SCRIPT CLOCK=\"DAY 1\">wave</SCRIPT></SCRIPTS>",
			"!<SCRIPTS><SCRIPT TICKS=\"abc\">wave</SCRIPT></SCRIPTS>",
			"!<SCRIPTS><SCRIPT TIME=\"abc\">wave</SCRIPT></SCRIPTS>"},
		{"SoundEcho", "10", "RANGE=10 ACCURACY=50", "ACCURACY=50 RANGE=10", "RANGE=7", "", "!BOGUS",
			"!RANGE=abc", "!10 20",
			"4",
			"range=10 accuracy=85"},
		{"TemporaryAffects", "", "-Spell_Fly", "Spell_Fly 10", "Spell_Fireball 20 glow bright",
			"+Spell_Fly 10", "++Spell_Fly 10", "+#Spell_Fly 10", "#Spell_Fly 10", "AMBIANCE 10 glows",
			"+BINDTO fred the fighter", "!Spell_Fly", "!BOGUS", "!+BINDTO", "!BINDTO fred",
			"!-Spell_Fly 10",
			"+Mood 10 HAPPY",
			"+Clericness 20 Healer",
			"+Prop_Hidden 10"},
		{"TemporaryImmunity", "+Spell_Fireball", "Spell_Fireball/1000;Spell_Shield/2000",
			"Spell_Shield/2000;Spell_Fireball/1000", "Spell_Fireball/1000;", "", "!BOGUS",
			"!Spell_Fireball/abc", "!Spell_Fireball", "!+", "!+Spell_Fireball/1000",
			"Disease_Cold/12312312323;Spell_Fireball/123123132"},
		{"TriggeredAffects", "", "-Spell_Fly", "ID=Spell_Fly TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD",
			"ONTRIGGER=ADD TRIGGER=SITTING TICKS=10 ID=Spell_Fly", "ID=Spell_Fly TICKS=10 TRIGGER=SITTING "
			+ "ONTRIGGER=ADD PARMS=\"glow bright\" MESSAGE=\"shimmers\"",
			"+ID=Spell_Fly TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD", "(ID=Spell_Fly TICKS=10 TRIGGER=SITTING "
			+ "ONTRIGGER=ADD)(ID=Spell_Shield TICKS=5 TRIGGER=SITTING ONTRIGGER=REMOVE)",
			"ID=Spell_Fly TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD IMEANIT=true INVOKE=false",
			"ID=Disease_Cold TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD",
			"ID=AMBIANCE TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD PARMS=glows", "!BOGUS",
			"!ID=Spell_Fly TICKS=abc TRIGGER=SITTING ONTRIGGER=ADD",
			"!ID=Spell_Fly TICKS=10 TRIGGER=SITTING ONTRIGGER=MAYBE",
			"!++ID=Spell_Fly TICKS=10 TRIGGER=SITTING ONTRIGGER=ADD"},
		{"WanderHomeLater", "", "areaok=true once=true minticks=10", "minticks=10 once=true areaok=true",
			"destroy=false", "!BOGUS", "!areaok", "!minticks=abc",
			"once=false areaok=true minticks=10 maxticks=20"},
		{"Poison", "RANK=1.5 ITEMAMBIANCE=\"foul stench\" MOBAMBIANCE=\"sickly glow\"",
			"MOBAMBIANCE=\"sickly glow\" RANK=1.5 ITEMAMBIANCE=\"foul stench\"",
			"ITEMAMBIANCE=stench RANK=2", "RANK=2 ITEMAMBIANCE=stench", "RANK=1.5", "", "!BOGUS=1",
			"!RANK=abc", "!RANK="},
		{"UniPoison", "RANK=1.5 NAME=\"Deadly Venom\" DAMAGE=5",
			"DAMAGE=5 RANK=1.5 NAME=\"Deadly Venom\"", "AFFECTTARG MOOD=angry", "MOOD=angry AFFECTTARG",
			"RANK", "", "!BOGUS=1", "!RANK=abc", "!123=abc"},
		{"Prop_AbsorbDamage", "50% +ALL -SILVER -CLOTH -LEATHER", "5 +ALL -MAGIC -SLASHING",
			"25% +ALL -LEVEL15", "15% +BASHING 1 +IRON 3 +STEEL 15% +MAGIC", "ENHANCED", "!BOGUS",
			"!+BOGUS", "!ALL", "!+", "!+50", "!50.5", "!50 %",
			"+INVOCATION/EVOCATION", "-FIND/REMOVE_TRAPS", "+THIEF_SKILL", "+BINDING",
			"5 +ALL -MAGIC -SLASHING -FROSTING"},
		{"Prop_CombatAdjuster", "", "ATTACK+10", "ATTACK-20", "ATTACK=5", "DAMAGE=5 ATTACK+10",
			"SPEED-3 DAMAGE=2 ATTACK=1", "HP+100 MANA-50 MOVE+10 ARMOR=25", "ATTACK=-5", "!ATTACK",
			"!ATTACK 10", "!ATTACK+abc", "!BOGUS+5", "!ATTACK=5.5", "!ATTACK=+5", "!ATTACK+",
			"ATTACK+25 DAMAGE-20 MANA=1000"},
		{"Prop_CommonTwister", "", "SKILL=* MASK=iron", "MASK=iron SKILL=*",
			"SKILL=Spell_Fireball MASK=steel", "MASK=steel SKILL=Spell_Fireball",
			"SKILL=* MASK=iron;MASK=steel SKILL=Spell_Fireball", "!BOGUS",
			"!SKILL=NotARealAbility MASK=iron", "!MASK=", "!SKILL=* MASK=iron BOGUS",
			"skill=Foraging mask=berries name=\"some corn\" display=\"some corn is here\" material=corn",
			"skill=* mask=* name=\"some stuff\" display=\"some stuff\";skill=* mask=* name=\"some other\" display=\"some other\""},
		{"Prop_AffectReTick", "", "SCAN=MOBS,ITEMS Spell_Fireball=@x1*2",
			"Spell_MagicMissile=@x1/3 SCAN=MOBS", "SCAN=MOB,ITEM,OWNER,OWNERS Spell_Fireball=@x1+1",
			"SCANMASK=\"-LEVEL +>=10\" Spell_Fireball=\"@x1 * 2\"", "SCANMASK=-PLAYERS Spell_MagicMissile=@x1",
			"!SCAN=BOGUS Spell_Fireball=@x1*2", "!Spell_NotARealAbility=@x1*2",
			"!Spell_Fireball=@x1)", "!Fireball=@x1*2",
			"scan=\"items,mobs\" scanmask=\"-levels +>5\" Prayer_Bless=\"@x1+1\""},
		{"Prop_AddDamage", "50%", "-3", "70% 5", "\"SLASHING\"", "\"CAST_SPELL\"",
			"50% \"SLASHING\" \"CAST_SPELL\"", "-3 \"PIERCING\" \"CAST_SPELL\";SMASK=\"-LEVEL +5\"",
			"5 SLASHING FROST", "5 SLASHING FROST ; TMASK=\"-RACE +ORC\"",
			"!BOGUS", "!\"WRONGTYPE\"", "SLASHING", "CAST_SPELL", "!WRONGTYPE",
			"50% PIERCING"},
		{"Prop_Artifact", "", "AUTODROP=true NOCAST=false", "NOCAST=false AUTODROP=true NODB=true",
			"AUTODROP=true;Sword@1", ";Sword@1",
			"nomobs=false"},
		{"Prop_ClanEquipment", "FIRE 5 Clan Type", "FIRE 5 \"Clan Name\" \"Some Type\"",
			"\"COLD\" 3 \"Big Clan\" \"Other Type\"", "ACID 2 \"Clan\" Type",
			"!FIRE nope \"Clan\" \"Type\"", "!FIRE 5 \"Clan\"",
			"Acid 5 \"The Skooters\" \"Guild\""},
		{"Prop_CloseCommand", "", "noclose", "close door", "message=You can't close that",
			"noclose;close door", "message=You can't;close door;noclose", "close door;",
			"twist knob;tw knob;twi knob;noclose",
			"smack botto*"},
		{"Prop_ClosedDayNight", "", "DAY HOURS=8-17", "HOURS=8-17 DAY",
			"SLEEP \"WARNMSG5=Closing soon\"", "\"HOME=The Tavern\" DAY", "\"SHOPMSG=We are closed\" DAY",
			"LOCKUP SIT HOURS=20-6 MASK=\"-RACE +ELF\"", "DAY MASK=-RACE +ELF",
			"DAY",
			"SLEEP HOURS=5-10",
			"\"Home=*ROOMID*\" SLEEP LOCKUP MASK=-RACE +ELF",
			"\"Home=Bob`s House\" SLEEP LOCKUP \"SHOPMSG=Go Away! I'm Closed!\""},
		{"Prop_ClosedSeason", "", "WINTER NIGHT", "NIGHT WINTER", "SUMMER RAIN MASK=-RACE",
			"WINTER MASK=-PLAYERS", "WINTER MASK = -PLAYERS",
			"DAY",
			"WINTER BLIZZARD MASK=-RACE"},
		{"Prop_Doppleganger", "", "MAX=27 MIN=27", "MIN=27 MAX=27", "ASMATERIAL=\"IRON\" MIN=27 MAX=27",
			"LEVELPCT=75 LEVELADD=5 DIFFGRP=true", "SAVEPCT=\"30\" DIFFPCT=80 MIN=20 MAX=40",
			"LEVELPCT=25 SAVEPCT=0 DIFFPCT=100", "LEVELPCT=\"75\" SAVEPCT=\"0\" DIFFPCT=\"100\"",
			"LEVELPCT=75", "!DIFFPCT=\"abc\"", "!LEVELPCT=bad", "10", "50%", "!BOGUSKEY=x",
			"!MATERIALS_METALLER",
			"150%",
			"MAX=20 MIN=5 LEVELADD=0 LEVELPCT=100% PLAYERSONLY=false",
			"MAX=20 MIN=5 ASMATERIAL=IRON"},
		{"Prop_ImproveGather", "AMT=7", "SKILLS=\"Spell_Fireball,Spell_MagicMissile\"", "SKILLS=\"ALL\"",
			"MASK=\"-RACE ROCK\"", "AMT=3 SKILLS=\"Spell_Fireball,Spell_MagicMissile\"",
			"MASK=\"-RACE ROCK\" AMT=5 SKILLS=\"ALL\"",
			"AMT=4 SKILLS=\"Spell_Fireball,Spell_MagicMissile\" MASK=\"-RACE ROCK\"", "!BOGUS=x",
			"!SKILLS=\"Fireball\" XTRA=5", "",
			"amt=3 mask=\"-SEASON +SPRING\" skills=Farming,Foraging"},
		{"Prop_ItemBinder", "", "TO=CHARACTER", "TO=CLAN", "TO=PLAYER", "TO=NPC", "TO=NOONE", "ON=EQUIP",
			"ON=PICKUP", "BOUND=\"Bob The Builder\"", "DEATHKEEP=true",
			"MESSAGE=\"the item binds to you!\"", "TO=PLAYER ON=PICKUP BOUND=\"Bob The Builder\" DEATHKEEP="
			+ "true MESSAGE=\"the item binds to you!\"",
			"TO=NOONE ON=PICKUP BOUND=\"the graveyard\" DEATHKEEP=false",
			"TO=CLAN ON=PICKUP BOUND=\"the clan vault\"",
			"TO=CHARACTER ON=PICKUP MESSAGE=\"Bound -- you can't do that.\""},
		{"Prop_LangTranslator", "", "Elvish", "50 Elvish", "50% Draconic", "Elvish 'hello",
			"'greetings Draconic", "`bonjour` Draconic", "#Zac Elvish", "NOTRANSLATE",
			"Elvish NOTRANSLATE Goblinese 50", "25% Draconic 'hail 50% Goblinese #Zac NOTRANSLATE",
			"Elvish 50% 25 Draconic", "!BOGUSLANG", "#Zac",
			"100% Dwarven 50% Elvish",
			"Dwarven Elvish",
			"NOTRANSLATE 75% `smile `beer Dwarven #BOB"},
		{"Prop_LimitedContents", "", "5", "5 -RACE +ELF", "5;10", "5 -RACE +ELF;10 -CLASS +Fighter",
			"MSG=\"only five\"", "ACTUAL=false", "ACTUAL=true MSG=\"do not add more\"",
			"5 -RACE +ELF;10;MSG=\"only five\" ACTUAL=false",
			"3 -javaclass +genweapon",
			"3;msg=\"Can't do it!\""},
		{"Prop_ItemTransReceiver", "", "any string at all", "KEY=value junk;&^%$ 42",
			"KEYX123"},
		{"Prop_ItemTransporter", "", "any string at all", "KEY=value junk;&^%$ 42",
			"KEYX123"},
		{"Prop_LanguageSpeaker", "", "PLAYERS=true", "NOMOBS=true", "HOMEONLY=true",
			"PLAYERS=true NOMOBS=true HOMEONLY=true LANGUAGE=\"Common\"", "LANGUAGE=\"Common\"",
			"PLAYERS=true LANGUAGE=\"Draconic\";-RACE +ELF",
			"LANGUAGE=Dwarven", "LANGUAGE=Dwarven players=true ; -NAMES +BOB",
			"LANGUAGE=SignLanguage homeonly=true ; -NAMES +BOB",
			"!PLAYERS=yes NOMOBS=true HOMEONLY=true LANGUAGE=\"Common\"", "!LANGUAGE=\"NotARealAbility\""},
		{"Prop_RoomForSale", "Bob/100000", "Bob/RENTAL 1000", "Bob/GRID 1500", "Bob/ALLOWTHEFT 1200",
			"Bob/TAX500X 13000", "Bob/RENTAL GRID ALLOWTHEFT TAX720X 2500",
			"Bob/GRID RENTAL TAX720X ALLOWTHEFT 2500", "Bob/GRID ALLOWTHEFT RENTAL 1750", "!Bob/BOGUS 1000",
			"!Bob/TAXBADX 1000", "!Bob/RENTAL=1 1000", "/RENTAL GRID 1800", "!Bob//RENTAL GRID 1800",
			"!//RENTAL GRID 1800",
			"1000000",
			"Bob/1000000"},
		{"Prop_AreaForSale", "Bob/100000", "Bob/RENTAL 1000", "Bob/ALLOWTHEFT 1200", "Bob/TAX500X 13000",
			"Bob/RENTAL ALLOWTHEFT TAX720X 2500", "Bob/TAX720X ALLOWTHEFT RENTAL 2500",
			"Bob/ALLOWTHEFT RENTAL 1750", "/RENTAL 5000", "!Bob/BOGUS 1000", "!Bob/TAXBADX 1000",
			"!Bob//RENTAL ALLOWTHEFT 5000", "!//RENTAL 5000",
			"1000000"},
		{"Apothecary", "ANTIDOTE", "", "!BOGUS"},
		{"Skill_CaravanTravel", "FULL", "", "!BOGUS"},
		{"Skill_SeaNavigation", "FULL", "", "!BOGUS"},
		{"Chant_FilterWater", "", "!9", "!9/9", "9/9;~", "9/9;~old drink text",
			"9/9;a flask of fresh water~old text", "9/9;name", "9/9;name~"},
		{"Chant_SummonAnimals", "", "GenMob", "Human", "3/GenMob", "3+2/Human", "2*3/GenMob",
			"!abc/Human", "!3d4/Human", "!3/NotAMob", "!3/2+2"},
		{"Pregnancy", "", "1000/2000/Bob/1XHuman", "1000/2000/Bob/Human",
			"1000/2000/Bob the Bold/3XHuman/Human/M", "1000/2000/Bob/2XHuman/Elf/F",
			"1000/2000/Bob/1XHuman/Human", "!1000/2000/Bob", "!1000/2000/Bob/1XNotARace",
			"!1000/2000/Bob/1XHuman/NotARace", "!1000/2000/Bob/1XHuman/Human/Q",
			"1000/2000//Human/Human/M", "1000/2000//1XHuman/Elf/F",
			"106222323232/12312232322/Bob/Human"},
		{"Prop_EnterAdjuster", "", "cha+5", "cha-5 str+2", "Spell_Fireball",
			"Spell_Fireball;cha+5", "Spell_Fireball;Spell_Sleep;arm-25;gen=M", "gen=M",
			"!gen=Q", "gen=MALE", "gen=FEMALE", "rac=Elf", "!rac=NotARace", "cha+5 MASK=-RACE +Dog",
			"!cha", "!cha+abc", "!bogus+5",
			"str+2 dex-2 move+100 MASK=-Race +Dwarf",
			"str+2 dex-2 move+100 class=thief race=elf gender=F;Prayer_Bless;",
			"str+2 gender=F;Prayer_Bless;MASK=-Race +Dwarf", "trains+25"},
		{"Prop_FightSpellCast", "", "ALLMOBS", "NOOWN;Spell_Fireball", "LEVEL=5;Spell_Fireball",
			"25% Spell_Fireball(whatever)", "ALLMOBS;50% Spell_Sleep", "MASK=-ALIGN +GOOD",
			"50%;Spell_Invisibility;Prayer_Sanctuary",
			"90%;Spell_Portal(Somewhere else);Prayer_SummonElemental(/FIRE)",
			"!ALLMOB", "!LEVEL=abc", "!NotAnAbility",
			"Spell_Portal(Somewhere else);MASK=-RACE +Dwarf"},
		{"Prop_Fumble", "", "CHANCE=50%", "CHANCE=0.25", "CHANCE=50% ATYPE=SPELL,SKILL ADOMAIN=STEALTHY", "ITEM=WORN", "!ITEM=HELD",
			"PRIVATE=TRUE", "WEAPON=FALSE", "AID=Spell_Fireball", "AID=Spell_Fireball,Spell_Sleep",
			"!AID=NotAnAbility", "ATYPE=SPELL", "ATYPE=ALL", "ATYPE=SPELL,SONG",
			"ADOMAIN=DIVINATION", "ADOMAIN=DIVINATION,ALTERATION", "AFLAG=BINDING",
			"AFLAG=BINDING,HOLY", "!ATYPE=NotAType", "!ADOMAIN=NotADomain", "!AFLAG=NotAFlag",
			"CAST=NOUNINVOKE", "CAST=TICKS=5", "CAST=50% Spell_Fireball",
			"CAST=50% Spell_Fireball(LIGHT)", "CAST=NOUNINVOKE,50% Spell_Fireball(LIGHT;MAGIC)",
			"MSG=\"You fumble it!\"", "MASK=-RACE +Dog", "!CHANCE=abc",
			"chance=50% mask=\"-race +elf\" aid=Spell_Fireball,Spell_Light",
			"chance=50% atype=spell cast=Spell_Fireball"},
		{"Prop_HaveAdjuster", "", "cha+5", "cha-5", "cha=18", "maxstr+2", "abi+3 arm-25",
			"savefir+10", "gen=M", "!gen=Q", "rac=Elf", "!rac=NotARace", "MULTIPLYPH=TRUE",
			"RONDEATH=FALSE", "ALLSET=thorset", "spe+1.5", "hit+50 hun-10",
			"AMBIANCE=\"soft glow\"", "cha+5 MASK=-RACE +Dog", "!cha", "!cha+abc",
			"!bogus+5", "!DEITY=NotADeity", "ABLEPROFS=Spell_Fireball(+5)",
			"ABLEPROFS=Spell_Fireball(+5),Fighter_Kick(+2)", "ABLETICKS=Spell_Fireball(+1)",
			"str+2 ableprofs=\"spell_fireball(10)\" MASK=-Race +Dwarf",
			"str+2 dex-2 class=thief race=elf allset=aname-3",
			"!ABLEPROFS=NotARealAbility(+5)", "!ABLEPROFS=Spell_Fireball(abc)",
			"!ABLEPROFS=5", "gen=MALE", "gen=FEMALE", "dis=EVIL", "sen=SEE",
			"CHA+1 HITPOINTS+2", "hitpoints+80", "mana+65 int+1 wis+1",
			"armor-5 int+1 hit+35", "ARMOR+110 MULTIPLYPH=TRUE", "damage+1 mana+1 wis+1",
			"attack+200", "speed+0.10 hit+20 wis+2", "SAVEFIRE+100", "wisdom+2",
			"charisma-1", "savemagic+2", "savedisease+3",
			"mana+100;hit+100", "mana+'27'", "attack+2-", "clstart=1", "!saveslash"},
		{"Prop_Adjuster", "", "class=Barbarian clstart=6", "class=Fighter clstart=1",
			"class=Barbarian clstart=5", "class=Fighter clstart=4", "class=Assassin clstart=1",
			"ambiance+@tamed"},
		{"Prop_HaveResister", "", "FIRE", "FIRE 50%", "FIRE COLD 25%", "ALWAYS", "FIRE ALWAYS",
			"DEBUF-DURATION 50%", "MAGIC", "FIRE COLD 50", "FIRE 50% MASK=-RACE +Dog", "!FIR",
			"SLASH 25%", "PIERCE 10% BLUNT 5%", "WEAPONS 50%",
			"NON-MAGICAL-WEAPONS 25%", "NON-SILVER-WEAPONS 25%", "POISON -10%", "HOLY 50%",
			"TELEPORT ALWAYS", "Spell_Fireball 50%", "!BOGUSKEY", "!Spell_NotARealAbility 50%",
			"magic 50% poison -10%",
			"magic poison 50% pierce -10% MASK=-RACE +Dwarf"},
		{"Prop_HaveZapper", "", "-RACE +Dog", "CONTENT -RACE +Dog", "ACTUAL -CLASS +Fighter",
			"CONTENT ACTUAL -RACE +Elf", "25% -RACE +Dog",
			"MESSAGE=\"You cannot hold that!\" -RACE +Dog", "EVENT=GOT -RACE +Dog",
			"ACTUAL 50% EVENT=GOT -CLASS +Mage",
			"-class +mage -race +elf -evil",
			"MESSAGE=\"<O-NAME> flies off <S-NAME>\" -class +mage",
			"-class +mage \"event=accuse,trespassing\" \"message=^N\""},
		{"Prop_ItemSlot", "", "NUM=2", "TYPE=gem", "TYPE=\"magic gem\"", "LEVEL=NONE",
			"LEVEL=\"ADD\"", "!LEVEL=BAD", "REMOVABLE=TRUE", "!REMOVABLE=MAYBE", "!NUM=abc",
			"NUM=2 ; <ITEMS></ITEMS>", "; <ITEMS></ITEMS>",
			"NUM=2 REMOVABLE=FALSE TYPE=\"gem slots\" LEVEL=ADD ; <ITEMS></ITEMS>", "!abc",
			"NUM=4 TYPE=Gems REMOVABLE=TRUE"},
		{"Prop_SpellAdder", "", "NOUNINVOKE", "LEVEL=5", 			"MAXTICKS=10;TICKS=5",
			"50%;Spell_Invisibility;Prayer_Sanctuary",
			"50% Spell_Fireball", "50% Spell_Fireball(LIGHT)", "50% Spell_Fireball(LIGHT;MAGIC)",
			"Spell_Fireball;Spell_Sleep;50% Spell_MagicMissile(LIGHT)", "!BOGUS"},
		{"Spell_ColorSpray", "UNCONSCIOUS", "STUNNED", "", "!BOGUS"},
		{"Spell_Fear", "WEAK", "", "!BOGUS"},
		{"Spell_LimbRack", "ARMSONLY", "", "!BOGUS"},
		{"Prop_EnlargeRoom", "", "10", "+10", "/10",
			"2",
			"+2",
			"-2",
			"/2",
			"*2",
			"/2.5",
			"*1.5"},
		{"AnimalBonding", "", "Bob", "Bob the Ranger"},
		{"Antidote", "", "Spell_Fireball", "Poison", "Magic Missile", "!NotARealAbility",
			"bee sting"},
		{"DiligentStudying", "", "2", "-3", "!abc", "!5.5"},
		{"Chant_AlterTime", "", "1", "-1", "!2", "!0"},
		{"Chant_BestowName", "", "Bold", "the Bold", "Bob The Builder"},
		{"Chant_CharmAnimal", "", "Bob", "Bob the Charmer"},
		{"Chant_FindPlant", "", "rose", "big red rose"},
		{"Chant_Flood", "", "ATMOSPHERE=2", "!ATMOSPHERE=abc"},
		{"Chant_StoneFriend", "", "Bob", "Bob the Charmer"},
		{"Chant_SummonAnimal", "", "Human", "Elf", "!NotARealRace"},
		{"DiseaseCure", "", "Spell_Fireball", "Fireball", "Magic Missile", "!NotARealAbility",
			"cold"},
		{"Skill_ControlUndead", "", "Bob", "Bob the Necromancer"},
		{"Spell_Charm", "", "Bob", "Bob the Charmer"},
		{"Spell_Enthrall", "", "Bob", "Bob the Charmer"},
		{"SmokeRings", "", "STOP", "thick blue rings"},
		{"Spell_Torture", "", "HITONLY", "please stop hurting me"},
		{"Spell_Brainwash", "", "you love the archon", "obey"},
		{"Prop_NewDeathMsg", "", "you have died a painful death", "slain"},
		{"([STRING(prompt=Name/colh=Name).. ])", "", "Bold", "the Bold", "Bob The Builder"},
		{"KV=(\")[STRING(prompt=Value/colh=Value).. ](\")", "KV=\"a b c\"", "KV=abc", "KV=a b c",
			"!KV=\"a b c"},
		{"Bomb_Noxious", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_Pepper", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_Poison", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_Smoke", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_Sonic", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_SpellBlast", "", "Spell_Fireball", "!NotARealAbility"},
		{"Bomb_Spores", "", "Spell_Fireball", "!NotARealAbility"},
		{"Fighter_FavoredMount", "", "Equine,Horse", "Humanoid,Human", "!Horse,Equine", "!Equine",
			"!Equine,NotARace"},
		{"Fighter_Runover", "", "goblin", "Bob the Fighter"},
		{"GenTrap", "", "Spell_Fireball", "Poison", "!NotARealAbility"},
		{"PoisonousBite", "", "Spell_Fireball", "Poison", "!NotARealAbility"},
		{"Prayer_BlessedHearth", "", "Bob", "Bob the Builder", "The Red Hand Clan"},
		{"Prayer_BloodHearth", "", "Bob", "The Red Hand Clan"},
		{"Prayer_Designation", "", "the Chosen", "Bob the Bold"},
		{"Prayer_FindSacredItem", "", "relic", "big red relic"},
		{"Prayer_GreaterWardingGlyph", "", "Bob", "Bob the Fighter"},
		{"Prayer_GuardianHearth", "", "Bob", "The Red Hand Clan"},
		{"Prayer_ImprovedWardingGlyph", "", "Bob", "Bob the Fighter"},
		{"Prayer_InfuseBalance", "", "!NotARealDeity"},
		{"Prayer_InfuseDiscipline", "", "!NotARealDeity"},
		{"Prayer_InfuseHoliness", "", "!NotARealDeity"},
		{"Prayer_InfuseImpunity", "", "!NotARealDeity"},
		{"Prayer_InfuseModeration", "", "!NotARealDeity"},
		{"Prayer_InfuseUnholiness", "", "!NotARealDeity"},
		{"Prayer_LesserWardingGlyph", "", "Bob", "Bob the Fighter"},
		{"Prayer_Monolith", "", "STONE", "FIRE", "ice", "!WOOD", "!STONE FIRE"},
		{"Prayer_Sanctum", "", "Bob", "The Red Hand Clan", "Bob;msg"},
		{"Prayer_SummonElemental", "", "FIRE", "fire", "Earth", "AIR", "WATER", "!ICE", "!WOOD", "!FIRE AIR"},
		{"Prop_AstralSpirit", "", "SELF-RES", "self-res", "SELF-RES SELF-RES", "!SELF", "!BOGUS"},
		{"Prop_HaveEnabler", "", "NOUNINVOKE", "NOUNINVOKE;", "ONCLOSED;", "LEVEL=5;", "TICKS=5;", "Spell_Fireball;", "50% Spell_Fireball;", "Spell_Fireball;MASK=-NAME Bob", "NOUNINVOKE;MASK=-NAME Bob", "Spell_Fireball(param);"},
		{"Prop_MOBEmoter", "", "Emoter say hello", "say hello", "BOGUS foo", "Aggressive"},
		{"Prop_NoPKill", "", "10", "0", "-3", "!abc", "!1.5"},
		{"Prop_ReqHeight", "", "60", "0", "-5", "!abc",
			"12"},
		{"Prop_RoomDark", "", "HOURS=18", "HOURS=18,6", "HOURS=\"18,6\"", "hours=18", "Hours=\"18\"", "!HOURS=18-6", "!HOURS=18,", "!HOURS=,18", "!BOGUS", "!18,6",
			"HOURS=1,4,0"},
		{"Prop_RoomLit", "", "HOURS=6", "HOURS=6,18", "HOURS=\"6,18\"", "hours=6", "!HOURS=6-18", "!BOGUS",
			"HOURS=1,4,0"},
		{"Prop_Smell", "", "<T-NAME> smells awful!", "CHANCE=50 <T-NAME> smells awful!",
			"EMOTE BROADCAST <T-NAME> smells awful!", "TICKS=5 A;CHANCE=10 B", "CHANCE=10", "TICKS=5",
			"emote broadcast a", "a;emote b;broadcast c", "<T-NAME> smells BAD!;<T-NAME> smells awful!",
			"<T-NAME> smells flowery!",
			"<T-NAME> smells awful!;<T-NAME> smells BAD!",
			"CHANCE=50 <T-NAME> smells awful!;CHANCE=10 <T-NAME> smells BAD!"},
		{"Prop_Retainable", "", "100000", "100 persist=true;10", "100;10", "100;10;12345",
			"100 PERSIST=true;10", "100;10;12345 PERSIST=true",
			"!abc;10", "!100 PERSIST=maybe"},
		{"Prop_RoomWatch", "", "*ROOMID*", "3001", "*ROOMID*;*ROOMID*", "prefix=Hello",
			"prefix=\"Hello World\"", "!BOGUS", "!#abc",
			"*ROOMID*;prefix=Throw the window you see ;*ROOMID*", "*ROOMID*", "*ROOMID*;*ROOMID*"},
		{"Prop_ShortEffects", "", "3 REMOTEOK;+SKILLFLAG -DANCING -SINGING -PLAYING",
			"5 LONGTIMEOK;+SKILLFLAG", "3 OWNER WEARER;+SKILLFLAG", "10;+SKILLFLAG"},
		{"Prop_Socials", "", "name=USE srccode=V yousee=\"You use it.\"",
			"NAME=ROP SRCCODE=H TGTCODE=T YOUSEE=\"You rope it.\"",
			"MASK=\"-NAME +Bob\"", "WORNONLY=TRUE", "LOAD=\"specialSocials.txt\"",
			"name=USE;name=ROP",
			"name=USE srccode=V yousee=\"You use it.\" ;name=ROP srccode=H yousee=\"You rope it.\"",
			"name=USE srccode=V yousee=\"You use it.\";name=ROP srccode=H yousee=\"You rope it.\"",
			"!BOGUS=5", "!NAME", "!YOUSEE",
			"name=USE srccode=V yousee=\"You use it.\" ; name=ROP srccode=H ...",
			"load=\"specialSocials.txt\""},
		{"Prop_Sounder", "", "GET wiggles his bottom.",
			"wear $p looks good on you.;remove Now you don't look so good.;remove_room $n doesn't look so good.",
			"DAMAGE_ROOM <S-NAME> is hurt.", "sleep smiles evilly. MASK=-NAME +Bob",
			"PORTAL_ENTER wiggles his bottom.;sleep smiles evilly. MASK=-NAME +Bob",
			"!BOGUS x"},
		{"Prop_StatAdjuster", "", "CON=1", "STR=3 INT=5 DEX=2 CON=-3 CHA=-2 WIS=-1",
			"ADJMAX=TRUE", "STR=3 ADJMAX=true", "maxstrength=5",
			"!BOGUS=5", "!STR", "!STR=abc", "!ADJMAX=maybe"},
		{"Prop_StatTrainer", "", "BASEVALUE=10 CON=10",
			"STR=30 INT=15 DEX=20 CON=0 CHA=0 WIS=0 NOTEACH", "NOTEACH", "noteach basevalue=-1",
			"!BOGUS=5", "!STR=abc", "!STR", "!BASEVALUE"},
		{"Prop_TattooAdder", "", "MANLYMEN", "-MANLYMEN", "+-MANLYMEN", "+~MANLYMEN",
			"+-~MANLYMEN", "+34 MANLYMEN", "ACCOUNT MANLYMEN"},
		{"Prop_Tattoo", "", "tattoo", "tattoo;another", "tattoo;respect", "account 5 tattoo;another", ";UNDEADKILLER;MANLYMEN;", "account 5 tattoo name;another", "5;", "account 5 tattoo;other 3 ink", "!;"},
		{"Prop_TicketTaker", "", "1000", "a ticket", "a ticket please", "abc", "10.5",
			"100",
			"a red ticket"},
		{"Ranger_Enemy1", "", "Humanoid", "Equine", "Unique", "!Human", "!NotARace"},
		{"Skill_Enslave", "", "Bob", "BOGUS", "MASTER=Bob", "MASTER=Bob PRICE=100", "MASTER=\"Bob the Bold\" PRICE=100", "!Bob the Bold"},
		{"Skill_Mimicry", "", "Bob", "Bob the Bold"},
		{"Skill_NavalTactics", "", "FOLLOW", "follow", "APPROACH", "RETREAT", "FLEE", "!BOGUS", "!FOLLOW APPROACH"},
		{"Skill_ResearchItem", "", "ancient swords", "Bob the Bold", "x;y"},
		{"Skill_ResearchRegionMap", "", "northern regions", "old maps"},
		{"Skill_Resistance", "", "FIRE", "fire", "SAVE VS FIRE", "SAVE VS POLYMORPH/PETRIFY", "POLYMORPH", "SAVEBLUNT", "GENERAL", "!FIRE COLD", "!BOGUS", "!SAVE VS", "!Resistance"},
		{"Skill_LightPlacebo", "", "+25", "+0", "+-25", "!25", "!-25", "!+", "!++25", "!+25 25", "!+abc", "!+1.5"},
		{"Spell_ArcanePossession", "", "Bob", "Bob the Bold"},
		{"Spell_AweOther", "", "Bob", "Bob the Bold"},
		{"Spell_Boomerang", "", "Bob", "Bob the Bold"},
		{"Spell_DetectWeaknesses", "", "Bob", "Bob the Bold"},
		{"Spell_DisguiseUndead", "", "zombie", "undead warrior"},
		{"Spell_EnchantArrows", "", "2", "0", "-3", "!abc", "!1.5"},
		{"Spell_FlamingArrows", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Spell_GroupStatus", "", "Leader", "Bob the Bold"},
		{"Spell_Grow", "", "100", "0", "-3", "!abc", "!1.5"},
		{"Spell_HardenBullets", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Spell_HelpingHand", "", "Bob", "Bob the Bold"},
		{"Spell_IdentifyObject", "", "glowing", "blue and shiny"},
		{"Spell_ImprovedClanWard", "", "RANK=5", "CLAN=MyClan", "CLAN=\"MyClan\"", "NOSNEAK=true", "NOSNEAK=false", "NOFOLLOW=true", "RANK=5 CLAN=\"MyClan\"", "CLAN=\"MyClan\" RANK=5", "RANK=5 RANK=6", "rank=5 clan=myclan", "RANK=5 CLAN=MyClan NOSNEAK=true NOFOLLOW=true", "!NOSNEAK", "!NOSNEAK=on", "!NOSNEAK=", "!NOFOLLOW", "!BOGUS=5", "!RANK=abc", "!RANK=5 NOSNEAK NOFOLLOW", "!RANK=5;CLAN=MyClan", "!CLAN="},
		{"Spell_ClanWard", "", "RANK=5", "CLAN=MyClan", "CLAN=\"My Clan\"", "NOSNEAK=true", "NOFOLLOW=false",
			"RANK=5 CLAN=\"My Clan\" NOSNEAK=true NOFOLLOW=true", "rank=5 clan=myclan",
			"!RANK=abc", "!BOGUS=5", "!NOSNEAK"},
		{"Spell_Gate", "", "Midgaard", "*ROOMID*"},
		{"Spell_InsectPlague", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Spell_KeenEdge", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Spell_MagicBullets", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Spell_MinorImage", "", "Bob", "Bob the Bold"},
		{"Spell_Polymorph", "", "Human", "human", "Elf", "!NotARace"},
		{"Spell_PolymorphSelf", "", "Human", "human", "Elf", "!NotARace"},
		{"Spell_Portal", "", "Midgaard", "*ROOMID*"},
		{"Spell_PortalOther", "", "Midgaard", "*ROOMID*"},
		{"Spell_ShapeObject", "", "hammer", "long sword"},
		{"Spell_SpottersOrders", "", "Bob", "Bob the Bold"},
		{"Spell_StoreSpell", "", "Spell_Fireball", "Spell_Fireball/5", "Spell_Fireball/5/", "!Spell_Fireball/", "!NotAnAbility/5", "!Spell_Fireball/abc", "!/5", "!5", "!Spell_Fireball/5/extra"},
		{"Spell_TrueName", "", "Bob", "Bob;", "Bob;<MOB></MOB>", "Bob;<MOB/>", "!Bob;badxml", "!Bob;<MOB>", "!;<MOB></MOB>", "!Bob;Bob;Bob"},
		{"Spell_WardArea", "", "Bob", "Bob the Bold"},
		{"Spell_WizardLock", "", "5", "5 MALICIOUS", "5 malicious", "!MALICIOUS", "!MALICIOUS 5", "!5 BOGUS", "!5 5", "!abc", "!5 MALICIOUS MALICIOUS", "!5MALICIOUS"},
		{"Spell_WizardsChest", "", "Bob", "Bob the Bold"},
		{"Thief_BuriedTreasure", "", "Bob", "Bob the Bold"},
		{"Thief_ConcealDoor", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Thief_ConcealPathway", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Thief_ConcealWalkway", "", "5", "0", "-3", "!abc", "!1.5"},
		{"Thief_DeathTrap", "", "Bob", "Bob the Bold"},
		{"Thief_Informant", "", "Warrant", "warrant", "5", "5.25", "Bob the Bold"},
		{"Thief_Lore", "", "Bob", "Bob the Bold"},
		{"Thief_Mark", "", "Bob", "Bob/10", "Bob/0", "Bob/-3", "!Bob/abc", "!Bob/", "!Bob/1.5", "!Bob/5/6", "!/5"},
		{"Thief_MaskFaith", "", "NONE", "none", "!NotADeity"},
		{"Thief_NameUrchin", "", "Bob", "Bob the Bold"},
		{"Thief_PetSteal", "", "Bob", "Bob the Bold"},
		{"Thief_Racketeer", "", "Bob", "Bob the Bold"},
		{"Thief_TagTurf", "", "Bob", "Bob the Bold"},
		{"Trap_Ignition", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_Infected", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_Needle", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_NeedlePrick", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_PoisonGas", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_SleepGas", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_Snare", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_SpellBlast", "", "Spell_Fireball", "!NotAnAbility"},
		{"Trap_SporeTrap", "", "Spell_Fireball", "!NotAnAbility"},
		{"WildTagTurf", "", "Bob", "Bob the Bold"},
		{"Prop_ItemSlotFiller", "NUM=4 TYPE=Gems", "NUM=1 TYPE=\"wandcore\" SKIPS=\"PROP_WEARADJUSTER,SPELL_FIREBALL\" ADDS=\"Prop_WearAdjuster(mana+100),Spell_Fireball()\"", "!NUM=abc TYPE=\"x\"", "NUM=1 TYPE=\"x\" SKIPS=\"\" ADDS=\"\"", "!NUM=1 TYPE=\"x\" BOGUS=y"},
		{"Prop_LimitedEquip", "5", "3;ID=\"my unique id\" MESSAGE=\"Can't do it!\" MASK=\"-NAME Bob\"", "!abc",
			"3",
			"3;id=\"my unique id\" message=\"Can't do it!\""},
		{"Prop_LocationBound", "ROOM ;PLAYEROK ;TIMEOUT=44", "AREA ;ABSOLUTE", "!ROOM;BAD",
			"AREA", "*ROOMID* ;PLAYEROK", "*AREAID* ;PLAYEROK"},
		{"Banishment", "*AREAID*"},
		{"Prop_ModExperience", "+20% SELF RIDEOK", "500", "=10%", "[+20% SELF RIDEOK;-race +horse],[=10%;-race +elf]", "!BAD",
			"500;-race +orc",
			"+20%;-class +Fighter +Mage -Race +Elf",
			"*2"},
		{"Prop_ModFaction", "alignment.ini: 500", "alignment.ini: 500;-race +orc", "=10%", "+20%", "+alignment.ini:*2", "!BOGUS",
			"examples/reputation.ini: +20%"},
		{"Prop_MoveRestrictor", "MESSAGE=\"<S-NAME> will not enter!\" CHANCE=50 PUBLIC=TRUE DISMOUNT=TRUE NODOMAINS=\"WOODS,SWAMP\" ONLYDOMAINS=\"STONE\" SEARCH=\"bad room\" MSEARCH=\"goblin\" ISEARCH=\"sword\" NOLOCALES=\"CaveRoom,TreeSurface\" ONLYLOCALES=\"CaveRoom\" CAST=\"Spell_Fireball(1)\"", "!CHANCE=abc",
			"nolocales=\"WOODS,SWAMP\" message=\"<S-NAME> will not enter!\" public=true"},
		{"Prop_MultiEffects", "Prop_WearAdjuster(INT+2),Prop_WearAdjuster(STR-2 MASK=-RACE +ELF)", "<PROP ID=\"Prop_WearAdjuster\">INT+2</PROP><PROP ID=\"Prop_WearAdjuster\">STR-2</PROP>", "!BAD"},
		{"Prop_NarrowLedge", "CHECK=16 NAME=\"the narrow ledge\"", "CHECK=25 NAME=\"a tightrope\"", "!CHECK=abc",
			"check=16 name=\"the narrow ledge\"", "CHECK=25 NAME=\"a tightrope\" ROOM=\"*ROOMID*\""},
		{"Prop_NoTeleport", "NOSUMMON=TRUE INTERAREAOK=FALSE MESSAGE=\"No!\"", "EXCEPTIONS=\"*ROOMID*,*ROOMID*\" NOSUMMON=TRUE", "!BAD",
			"exceptions=\"*ROOMID*,*ROOMID*\""},
		{"Prop_NoTeleportOut", "exceptions=\"*ROOMID*,*ROOMID*\""},
		{"Prop_OpenCommand", "NOOPEN;MESSAGE=Doorknob!!;twist knob;twi knob;smack botto*", "twist knob;NOOPEN;MESSAGE=\"Doorknob!!\";tw knob;twi knob", "",
			"smack botto*"},
		{"Prop_ReqLevels", "NOFOLLOW SYSOP", "ALL MESSAGE=\"No entry!\"", ">10", "<5", "=7", ">=10", "<=5",
			">10 <=5 NOFOLLOW MESSAGE=\"No entry!\"", "!BOGUS", "!>", "!>abc", "!>=abc",
			"<=10 >=5"},
		{"Prop_ReqStat", "", "strength<10 intelligence==5 wisdom>=3", "STRENGTH>15",
			"intelligence<=10", "constitution!=5", "charisma=10", "dexterity!5", "nosneak",
			"NOSNEAK strength>10", "nofol strength>=10", "maxstrength>5",
			"!bogus>10", "!strength>abc", "!strength"},
		{"Prop_OpenPassword", "", "open sesame", "swordfish", ";open sesame;<T-NAME> opens!",
			"Orcish;open sesame"},
		{"Prop_OutfitContainer", "", ";", ";<I>sword</I>", ";<I>sword</I><I>shield</I>",
			"!<I>sword</I>", "!;<I>sword"},
		{"Prop_PeaceMaker", "", "No Fighting Here!",
			"No Fighting Here!;Make Love, not War!;You should not do that.", "!msg;", "!;"},
		{"Prop_PropSetter", "", "ammocapacity=10", "trigger=get bubble=false ammocapacity=10",
			"trigger=always bubble=false capacity=\"@x1+${WEIGHT}+5\"",
			"ammocapacity=10 <PREVIOUS><PREV STAT=\"AMMOCAPACITY\" ID=\"123\">5</PREV></PREVIOUS>",
			"!BOGUS", "!name=Bob Smith"},
		{"Prop_QuestGiver", "", "TRIGGER=GET", "TRIGGER=\"GET\"", "TRIGGER=DEATH",
			"TRIGGER=SPEAK", "QUEST=\"save_the_day\"", "QUEST=GENERATE:level=5",
			"QUEST=\"save_the_day\" MESSAGE=\"You found a quest item\" trigger=GET",
			"DETAILS=FALSE OPTIONAL=TRUE TRIGGER=ENTER", "!TRIGGER=BOGUS", "!BOGUS",
			"quest=\"save_the_day\" message=\"You found a quest item\" trigger=GET"},
		{"Prop_ReqAlignments", "", "NOFOLLOW", "NOSNEAK", "ALL", "-ALL", "GOOD", "-GOOD",
			"+GOOD", "+EVIL", "-ALL +GOOD", "-EVIL -NEUTRAL", "!BOGUS",
			"-all +good"},
		{"Prop_ReqCapacity", "", "people=2", "players=3 mobs=2 indoor=true",
			"weight=2000 items=10 containersok=true droponly=false",
			"!PEOPLE=abc", "!BOGUS=x",
			"weight=2000 items=10"},
		{"Prop_ReqClasses", "", "NOFOLLOW", "NOSNEAK", "Thief", "-Thief", "+Thief", "-Mage",
			"-ALL", "-ALL +Thief", "-Thief -Mage", "!NotAClass",
			"-all +thief"},
		{"Prop_ReqEntry", "", "NOFOLLOW", "NOSNEAK", "ACTUAL", "\"message=Elves Only in there!\"",
			"\"event=accuse,trespassing\"", "-race +elf", "nosneak -race +elf",
			"\"message=Elves Only in there!\" nofollow -race +elf", "!\"message=oops",
			"\"event=accuse,trespassing\" \"message=^N\" -race +elf"},
		{"Prop_ReqRaces", "", "NOFOLLOW", "NOSNEAK", "Elf", "-Elf", "+Elf", "-Human", "-ALL",
			"-ALL +Elf", "-Elf -Human", "NOFOLLOW -Elf", "!NotARace", "!-NotARace",
			"-all +elf"},
		{"Prop_ReqTattoo", "", "NOFOLLOW", "NOSNEAK", "-all", "+manlymen", "-all +manlymen",
			"You can't go here!;-all +manlymen"},
		{"Prop_RestrictSkills", "", "SKILLS=Spell_Sleep", "SKILLS=Spell_Sleep,Spell_Fireball",
			"SKILLS=\"Spell_Sleep,Spell_Fireball\" MESSAGE=\"No!\" ONLYROOMS=\"UNDERWATER,AIR\"",
			"WEARONLY=TRUE SKILLS=Spell_Sleep", "!SKILLS=NotARealAbility", "!BOGUS",
			"SKILLS=\"Spell_Sleep,Skill_Recall\" MESSAGE=\"No!\" ONLYROOMS=\"UNDERWATER,AIR\""},
		{"Prop_RestrictSpells", "", "Spell_Sleep", "Spell_Sleep;Spell_Fireball",
			"Spell_Sleep;Chant_Uplift;", "Spell_Sleep;", "Spell_Sleep(Somewhere);Spell_Fireball",
			"!NotAnAbility", "!Spell_Sleep;BOGUS"},
		{"Prop_RoomRedirect", "", "*ROOMID*=-name +bob", "12=-name +bob", "BEACON=-name +bob",
			"=-name +bob", "*ROOMID*=-name +bob;*ROOMID*=+class +mage", "!BOGUS",
			"!*ROOMID*=-name +bob;", "*ROOMID*=-name +bob"},
		{"Prop_RoomView", "", "south", "north", "OUT", "DOWNINOUT", "LONGLOOK;south",
			"ATTACK;north", "!BOGUS", "*ROOMID*"},
		{"Prop_SparringRoom", "*ROOMID*"},
		{"Prop_UseAdjuster", "", "cha+5", "cha-5 reversed", "maxstr+2 cha-1 MASK=-Race +Dwarf",
			"REVERSED cha+5", "!cha+abc", "!BOGUS+5",
			"dex-1 reversed MASK=-Race +Dwarf", "move+100 class=thief race=elf gender=F"},
		{"Prop_WearAdjuster", "", "cha+5", "cha-5 LAYERED",
			"maxstr+2 hit-10 LAYERED MASK=-Race +Dwarf", "ALLSET=thorset cha+5", "!cha+abc",
			"!BOGUS+5", "!LAYERED BOGUS+5", "str+2 dex-2 class=thief race=elf allset=aname-3",
			"str+2 dex-2 move+100 LAYERED MASK=-Race +Dwarf",
			"mana+30 hit+30 attack-10 dam-1", "armor-15 hit+30 dex-1",
			"charisma-1", "savedisease+3", "hitpoints+25 LAYERED", "!armor+abc",
			"mana+10;hits+10;move+20;dex+1", "mana+5;hits+5;cha+1",
			"mana+20;hit+10;int+1;wis+1", "int+1;mana+1", "mana+10;hit+5;int+1",
			"mana+100;hit+100;attack+25;damage+1", "int+1;wis+1;mana+1",
			"armor+4;dam+3;attack+2", "hitpoints+'27'", "move+'27'", "move+'22'",
			"move+'42'", "mana+'32'", "mana+'23'", "mana+'20'", "mana+'82'",
			"prayer_wis+4 MASK=-class +mage",
			" armor-20 hit+30 mana+50 attack+2- damage+4"},
		{"Prop_WearEnabler", "", "NOUNINVOKE", "LAYERED", "LAYERED;", "ONCLOSED;", "LEVEL=5;",
			"TICKS=5;", "Spell_Fireball;", "50% Spell_Fireball;",
			"90%;Spell_Portal(Somewhere else);Prayer_SummonElemental(/FIRE)",
			"Spell_Fireball;Spell_Sleep;50% Spell_MagicMissile(LIGHT)", "Spell_Fireball;MASK=-NAME Bob",
			"NOUNINVOKE;MASK=-NAME Bob", "!BOGUS",
			"Spell_MageArmor;Spell_Shield",
			"Spell_MageArmor;LAYERED;Spell_Shield",
			"Spell_MageArmor;Spell_Shield; MASK=-RACE +Dwarf"},
		{"Prop_WearResister", "", "FIRE", "FIRE 50%", "MAGIC", "FIRE LAYERED",
			"magic 50% poison -10% LAYERED MASK=-RACE +Dwarf", "POISON -10%",
			"FIRE 50% MASK=-RACE +Dog", "!FIR", "!BOGUSKEY",
			"magic 50% poison -10%",
			"magic poison 50% pierce -10% MASK=-RACE +Dwarf"},
		{"Prop_WearSpellCast", "", "NOUNINVOKE", "LAYERED", "LEVEL=5", "TICKS=5",
			"Spell_Fireball;", "50% Spell_Fireball;",
			"90%;Spell_Portal(Somewhere else);Prayer_SummonElemental(/FIRE)",
			"Spell_Fireball;Spell_Sleep",
			"Spell_Fireball;MASK=-NAME Bob", "!BOGUS",
			"Spell_MageArmor;Spell_Shield",
			"Spell_MageArmor;LAYERED;Spell_Shield",
			"Spell_MageArmor;Spell_Shield; MASK=-RACE +Dwarf"},
		{"Prop_Trainer", "CON=10", "STR=30 INT=15 DEX=20 CON=0 CHA=0 WIS=0 NOTEACH",
			"all Fighter all Cleric", "Fighter", "all", "!BOGUS"},
		{"Prop_Transporter", "*ROOMID*", "*ROOMID*;sendenter=true", "*ROOMID*;SENDENTER=false",
			"*ROOMID*", "*ROOMID*;sendenter=true"},
		{"Prop_Undroppable", "message=\"You can't drop that.\"", "MESSAGE=no",
			"AMBIANCE=\"glow\"", "LOSTOFF=true", "!BOGUS"},
		{"Prop_Unsellable", "message=\"You can't sell that.\"", "MESSAGE=no",
			"DROPOFF=true", "SEXCEPTMASK=\"-race +elf\"", "!BOGUS"},
		{"Prop_UseEmoter",
			"chance=25;wiggles his bottom.;smiles evilly.;burps!",
			"smell chance=25 ;smells horrible!;is really stinky!",
			"chance=100 inroom=\"*ROOMID*,*ROOMID*\";looks horrible!;is bad!",
			"broadcast sound chance=25;grumbles!;eeeks!",
			"chance=25;sound grumbles!;visual leers broadly.;social smile",
			"!chance=abc"},
		{"Prop_WeaponImmunity",
			"+ALL -SILVER -CLOTH -LEATHER",
			"+ALL -MAGIC -SLASHING -FROSTING",
			"+ALL -LEVEL15",
			"+BASHING +IRON +STEEL +MAGIC",
			"+ALL +MAGICSKILLS +AXE +THROWN +DAGGER",
			"!+BOGUS"},
		{"Prop_WearOverride", "\"-PLAYERS\"", "DRESS CONTENTS \"-PLAYERS\"", "CONTENTS"},
		{"Prop_Weather", "RAIN", "RAIN CLIMATE_WET", "CLIMATE_WET", "CLIMASK_WET", "!BOGUS"},
		{"Skill_Befriend", "Bob=10", "Bob=10 RACE=Human", "Bob=10 RACECAT=Humanoid",
			"RACE=Human", "!Bob=abc", "!=10"},
		{"Skill_HireCrewmember", "Sea Hawk;TACTICIAN", "Sea Hawk;CAPTAIN", "Sea Hawk",
			"!Sea Hawk;GUNNER", "!;CAPTAIN"},
		{"Skill_QuickChange",
			"<ITEMS><I></I></ITEMS><ITEMLOCATIONS>1;</ITEMLOCATIONS><ITEMCONTAINERS>0;</ITEMCONTAINERS>",
			""},
		{"Skill_SeaCharting", "*ROOMID*", "*ROOMID*;*ROOMID*", "!Bogus#1"},
		{"Skill_Skillcraft", "Spell_Fireball", "Spell_Fireball,Spell_Sleep", "!NotARealAbility"},
		{"Skill_Spellcraft", "Spell_Fireball", "Spell_Sleep,Spell_Fireball", "!NotARealAbility"},
		{"Skill_StableMount",
			"<STABLE AREA=\"New Area\"><MOBS><MOB>Horse</MOB></MOBS></STABLE>", "", "!notxml"},
		{"Skill_TradeCharting", "*ROOMID*", "*ROOMID*;*ROOMID*", "!Bogus#1"},
		{"Skill_UnearthDemography",
			"<AREA NAME=\"New Area\"><RACE NAME=\"Human\"></RACE></AREA>", "", "!notxml"},
		{"Skill_Disguise", "RACE=\"Orc\"", "CLASS=\"Thief\"", "HEIGHT=\"1000\"",
			"RACE=\"Orc\" CLASS=\"Thief\" HEIGHT=\"1000\"",
			"HEIGHT=\"1000\" CLASS=\"Thief\" RACE=\"Orc\"", "!BOGUS=\"x\""},
		{"Song_Ode", "Bob|~|1[|]", "Bob|~|1[|]Sea|~|2[|]", "!Bogus"},
		{"Spell_DisguiseSelf", "RACE=\"zombie\"", "NAME=\"Bob\"", "CLASS=\"Mage\"",
			"GENDER=\"male\"", "RACE=\"zombie\" NAME=\"Bob\" CLASS=\"Mage\" GENDER=\"male\"",
			"GENDER=\"male\" CLASS=\"Mage\" NAME=\"Bob\" RACE=\"zombie\"", "!BOGUS=\"x\""},
		{"Spell_ImprovedPolymorph", "RACE=Human NOXP=false", "NOXP=true RACE=Orc",
			"!RACE=NotARace"},
		{"Spell_PlanarBlock", "fire,water", "water,fire", "water", "!notaplane"},
		{"Spell_PolymorphObject", "<ITEMS><I></I></ITEMS>", "", "!notxml"},
		{"Spell_Spellbinding", "1;2;3;", ""},
		{"Spell_Teleport", "New Area", "CASTMSG=\"Hello there\" THEME=rats AREASIZE=100",
			"AREASIZE=100 THEME=rats CASTMSG=\"Hello there\"", "!notanarea",
			"theme=rats areasize=100", "*AREAID*"},
		{"Spell_WizardsMark", "EXPIRE=86400000 WIZARD=\"Bob\"",
			"WIZARD=\"Bob Smith\" EXPIRE=123", "!EXPIRE=abc"},
		{"Thief_Articles", "Sea Hawk;GUNNER", "The Boat;BOARDER", "!Ship;PIRATE"},
		{"Thief_Bind", "ROPENAME=\"rope\"", "FORCESIT=true ALLOWBREAK=false",
			"ROPENAME=\"the ropes\" AMOUNT=100", "AMOUNT=100 ROPENAME=\"the ropes\"",
			"!FORCESIT=maybe"},
		{"Thief_Kidnapping", "NOASSIST=true ROOM=\"*ROOMID*\"",
			"ROOM=\"*ROOMID*\" NOASSIST=true",
			"ROOM=\"*ROOMID*\" NOASSIST=false INVOKER=\"Zed\"", "!NOASSIST=maybe"},
		{"Thief_KillLog",
			"<MOBS><MOB><NAME>Goblin</NAME><LEVEL>1</LEVEL><TOTAL>1</TOTAL><KILLS>1</KILLS></MOB></MOBS>",
			"", "!notxml"},
		{"Thief_PubContacts", "*ROOMID*", "*ROOMID*;*ROOMID*", "!Bogus#1"},
		{"Addictions", "pot pie;sugar"},
		{"Age", "106222323232", "10", "+9999"},
		{"AutoStack", "triggercount=1000 groupcount=10 checkticks=600"},
		{"Allergies", "STRAWBERRIES DWARF"},
		{"AmbianceAdder", "^^YGLOWING^^N;^^hshining^^n"},
		{"BadReputation", "45%"},
		{"BookLoaning", "DUEDAYS=12 MAXDAYS=24 MAX=2"},
		{"Disease_Hatred", "orcs=\"-race +orc\""},
		{"ExtraData", "<VARNAME>my value</VARNAME>"},
		{"Falling", "normal"},
		{"Mood", "PROUD", "HAPPY"},
		{"Prop_AbilityImmunity", "OWNER;Disease_Cold;Disease_Flu;Spell_Fireball", "Disease_Cold=<T-NAME> is immune to <O-NAME>;Spell_Fireball=<T-NAME> can't be burnt!"},
		{"Prop_Crawlspace", "height=24"},
		{"Prop_InstantDeath", "mask=\"-race +dwarf\"", "damage=10 dmgpct=0 msg=\"<S-NAME> <DAMAGES> <T-NAME>\""},
		{"Prop_NoCraftability", "-RACE +Elf"},
		{"Prop_Familiar", "rat", "RAT", "DOG", "0", "!bogusfamiliar"},
		{"Prop_NoPurge", "16885795721221", "10/31/2023 08:51 am"},
		{"Prop_PracticeDummy", "KILLABLE", "KILL", "!BOGUS"},
		{"Prop_PrivateProperty", "owner=\"bob\" expiresec=60"},
		{"Prop_ReRollStats", "BONUSPOINTS=5 PICKCLASS=TRUE"},
		{"Prop_SafePet", "MSG=\"<S-NAME> is forbidden to harm <T-NAMESELF>.\""},
		{"Prop_SpellReflecting", "min=1 max=30 chance=100 fade=0 remain=100", "max=10 chance=75 fade=1 remain=50"},
		{"Prop_Trashcan", "DELAY=4"},
		{"Prop_WeakBridge", "max=400 chance=75 down=300"},
		{"SlowLearner", "20%"},
		{"StdPlanarAbility", "Olympus"},
		// Operation miscTextFormat candidates (2026-11-17).  Values that are
		// documented in resources/help cite the entry beside them.
		{"Merchant", "<ISELL>1</ISELL>",
			"<IBUDJ>100000 DAY</IBUDJ>",
			"<ISELL>1</ISELL><IIMSK/>",
			"<ISELL>1</ISELL><IIMSK />",
			"<ISELL>1</ISELL><IIMSK/><IVTYP>BASIC</IVTYP><INVS></INVS>",
			"<ISELL>1</ISELL><IIMSK /><IVTYP>BASIC</IVTYP><IPREJ /><IBUDJ>100000 DAY</IBUDJ><IDVAL /><IGNOR /><PRICM /><INVS></INVS>",
			"<SHOP><IPREJ>0</IPREJ><IDVAL>1</IDVAL></SHOP>", "",
			// resources/help/arc_properties.ini:204 (legacy shop parms)
			"ISELL=WEAPONS IBUDJ=1000 IGNOR=-Race +Elf"},
		{"StdTrap", "`Bobby` \"Trap sprung!\" \"Take 5 damage\" :3/12:Spell_Fireball", "`Bobby` :3/12:Spell_Fireball", ":3/12:Spell_Fireball", "`Bobby`",
			// resources/help/traps.ini:73 (TRAP_CAVEIN parameters line)
			"`Bobby` \"The rocks fall!\" :3/12:"},
		{"Trap_Trap", "Spell_Fireball", "Spell_Fireball;Bob;5",
			// resources/help/traps.ini:155-157 (TRAP_ENTERSPELL examples)
			"Spell_FakeWeapon; sword"},
		{"Thief_SetAlarm", "LEVELS=5 TRACKLVL=12 ROOM=\"*ROOMID*\" DIR=4", "DIR=2 LEVELS=1"},
		{"Thief_Superstition", "<SAY>hi</SAY><WEAR>hat</WEAR><LANG>Common</LANG>",
			// resources/help/skill_help.ini (SUPERSTITION example phrase)
			"<SAY>i am the most awesome pirate in the whole wide world!</SAY><WEAR>hat</WEAR><LANG>Common</LANG>"},
		{"Thief_TapRoom", "SRC;*ROOMID*;layer1;5;17234567890123.714", "DST;*ROOMID*;my layer;2;12", "!SRC;*ROOMID*;layer1"},
		{"Thief_TrophyCount", "<MOBS><MOB><RACE>Orc</RACE><KILLS>2</KILLS></MOB></MOBS>"},
		{"Spell_Geas", "go kill the orc chief"},
		{"Paladin_SummonMount", "Bobby", "the lost boys"},
		{"Prayer_SanctifyRoom", "Bobby"},
		{"Copyright", "Bob"},
		{"Thief_SmugglersHold", "a small dog"},
		{"Prayer_ImbueShield", "Prayer_Bless", "!Spell_Fireball"},
		{"Skill_Songcraft", "Spell_Fireball", "Prayer_Bless, Prayer_CureLight"},
		{"Skill_Buck", "anything at all"},
		{"MakeTradeContacts", "Barko|General items|New Area|New Area#0;",
			"Barko|Weapons|New Area|New Area#0;Bobby|Armor|New Area|New Area#0;",
			"!Barko|Not a shop type|New Area|New Area#0;",
			"!Barko|General items|New Area",
			"!Barko|General items|No Such Area|New Area#0;",
			"!Barko|General items|New Area|No Such Area#0;",
			// a greedy placeholder stops at the first | even when that | is escaped,
			// so an escaped delimiter can be read back but never expressed here
			"!Bob\\|Jr|Armor|New Area|New Area#0;"},
		{"GenCraftSkill", "some text here"},
		{"GenGatheringSkill", "some text here"},
		{"GenWrightSkill", "some text here"},
		{"Spell_Scribe", "Spell_Fireball", "!NoSuchAbility", "!Prayer_Bless"},
		{"Spell_EnchantWand", "Spell_Fireball", "!NoSuchAbility", "!Prayer_Bless",
			// resources/help/spell_help.ini:943 ("resist cold")
			"Spell_ResistCold"},
		{"Spell_MagicItem", "Spell_Fireball", "!NoSuchAbility", "!Prayer_Bless",
			// resources/help/spell_help.ini:1952 ("Giant Strength")
			"Spell_GiantStrength"},
		{"Prayer_EnchantRelic", "Prayer_Bless", "!Spell_Fireball",
			// resources/help/prayer_help.ini:1101 ("cure light wounds")
			"Prayer_CureLight"},
		{"Chant_EnchantShards", "Chant_AcidRain", "!NoSuchAbility",
			// resources/help/chant_help.ini:612 ("moonbeam")
			"Chant_Moonbeam"},
		// Trap_EnterSpell extends Trap_Enter extends Trap_Trap, so this also proves
		// the Trap_Trap format is inherited; values from traps.ini:155-157.
		{"Trap_EnterSpell", "Spell_Fireball", "Spell_FakeWeapon; sword"},
		{"Trap_Launcher", "3/a projectile", "12/a throwing dagger"},
		{"Trap_WeaponSwing", "3/a club", "8/a rusty sword"},
		{"Trap_MonsterCage", "<MOBITEM><MOBNAME>a goblin</MOBNAME></MOBITEM>"},
		{"Trap_SnakePit", "<SNAKES><MOBITEM><MOBNAME>a snake</MOBNAME></MOBITEM><MOBITEM><MOBNAME>a snake</MOBNAME></MOBITEM></SNAKES>"},
	};

		@Override
	public String doTest(final MOB mob, final int metaFlags, final String what, final List<String> commands)
	{
		int testNum = 0;
		final StringBuilder miscFails = new StringBuilder("");
		final Room testRoom = (mob != null) ? mob.location() : CMLib.map().getRandomRoom();
		final String testRoomID = (testRoom != null) ? CMLib.map().getExtendedRoomID(testRoom) : "New Area#0";
		final String testAreaID = ((testRoom != null) && (testRoom.getArea() != null))
			? testRoom.getArea().Name() : "New Area";
		for(final String[] row : MISC_TESTS)
		{
			testNum++;
			final Ability miscAbility = CMClass.getAbility(row[0]);
			final String format;
			if(miscAbility != null)
			{
				format = miscAbility.miscTextFormat();
				if(format == null)
					return ("Error#" + testNum + ": ability '" + row[0] + "' could not produce a format");
			}
			else
				format = row[0];
			for(int v = 1; v < row.length; v++)
			{
				String val = row[v];
				final boolean shouldPass = !val.startsWith("!");
				if(!shouldPass)
					val = val.substring(1);
				val = val.replace("*ROOMID*", testRoomID).replace("*AREAID*", testAreaID);
				final String isInvalid = CMLib.ableParms().testParmsFormat(format, val);
				if((isInvalid == null) != shouldPass)
					miscFails.append("Error#" + testNum + ": " + (miscAbility != null ? "ability '" + row[0] + "' " : "")
						+ "with value '" + val + "' should " + (shouldPass ? "match" : "not match")
						+ ((isInvalid == null) ? "" : " (" + isInvalid + ")")).append("\n");
			}
		}
		if(miscFails.length() > 0)
			return miscFails.toString();
		// Test 44: A format-local prompt override is returned without changing the editor
		final AbilityParmEditor editor = CMLib.ableParms().getEditors().get("FREQUENCY");
		final String originalPrompt = editor.prompt();
		final String originalHeader = editor.colHeader();
		final AbilityParmEditor promptCopy = editor.copyOf();
		promptCopy.setPrompt("Recharge time");
		if(!promptCopy.prompt().equals("Recharge time"))
			return ("Error#44: copied editor did not return the overridden prompt");
		final AbilityParmEditor secondPromptCopy = editor.copyOf();
		secondPromptCopy.setPrompt("Cooldown");
		if(!secondPromptCopy.prompt().equals("Cooldown"))
			return ("Error#44: second copied editor did not retain its own prompt");
		if(!promptCopy.prompt().equals("Recharge time"))
			return ("Error#44: prompt override leaked between editor copies");
		if(!editor.prompt().equals(originalPrompt))
			return ("Error#44: copied prompt override changed the registered editor");
		// Test 45: A format-local column-header override is returned independently
		final AbilityParmEditor headerCopy = editor.copyOf();
		headerCopy.setColHeader("Recharge");
		if(!headerCopy.colHeader().equals("Recharge"))
			return ("Error#45: copied editor did not return the overridden column header");
		if(!editor.colHeader().equals(originalHeader))
			return ("Error#45: copied column-header override changed the registered editor");
		// Test 46: Local label resolution does not mutate the registered editor
		if((!editor.prompt().equals(originalPrompt))||(!editor.colHeader().equals(originalHeader)))
			return ("Error#46: local label lookup changed the registered editor defaults");
		// Test 47: Parsed placeholder arguments retain both independent labels
		try
		{
			final Method parseMethod = CMLib.ableParms().getClass().getDeclaredMethod("parseMTSequence", String.class, int.class, int.class);
			parseMethod.setAccessible(true);
			final String parseFormat = "[FREQUENCY(prompt=Recharge time/colh=Recharge)]";
			final Object token = parseMethod.invoke(CMLib.ableParms(), parseFormat, Integer.valueOf(0), Integer.valueOf(parseFormat.length()));
			final Field argsField = token.getClass().getDeclaredField("parameterArgs");
			argsField.setAccessible(true);
			final Map<?,?> args = (Map<?,?>)argsField.get(token);
			if((!"Recharge time".equals(args.get("PROMPT")))||(!"Recharge".equals(args.get("COLH"))))
				return ("Error#47: format-local prompt and column-header arguments were not retained");
		}
		catch(final Exception e)
		{
			return ("Error#47: format-local label arguments could not be inspected");
		}
		// Test 48: Local labels replace existing prompts without adding headings to composite editors
		try
		{
			final Map<String,AbilityParmEditor> editors = CMLib.ableParms().getEditors();
			final String codedSpellOutput = capturePrompt(editors.get("CODED_SPELL_LIST"),"Local spell label");
			if(!codedSpellOutput.contains("Local spell label"))
				return ("Error#48: coded spell list ignored its local prompt label ["+codedSpellOutput+"]");
			final String legacyCodedSpellOutput = capturePrompt(editors.get("CODED_SPELL_LIST"),null);
			if(!legacyCodedSpellOutput.contains("Effects:"))
				return ("Error#48: coded spell list changed its legacy summary label");
			final String pcodedSpellOutput = capturePrompt(editors.get("PCODED_SPELL_LIST"),"Local packed spell label");
			if(!pcodedSpellOutput.contains("Local packed spell label"))
				return ("Error#48: packed coded spell list ignored its local prompt label");
			final String legacyPcodedSpellOutput = capturePrompt(editors.get("PCODED_SPELL_LIST"),null);
			if(!legacyPcodedSpellOutput.contains("Effects/Behavs:"))
				return ("Error#48: packed coded spell list changed its legacy summary label");
			final String wearLocationOutput = capturePrompt(editors.get("CODED_WEAR_LOCATION"),"Local wear label");
			if(wearLocationOutput.contains("Local wear label")
			||(!wearLocationOutput.contains("Layer:"))
			||(!wearLocationOutput.contains("Wear on any one of:")))
				return ("Error#48: coded wear location added a local heading or lost a subfield label");
			final String legacyWearLocOutput = capturePrompt(editors.get("WEAR_LOC"),null);
			if(!legacyWearLocOutput.contains("Wear Location:"))
				return ("Error#48: WEAR_LOC changed its legacy prompt wording");
		}
		catch(final Exception e)
		{
			return ("Error#48: specialized prompt labels could not be verified");
		}
		// Test 55: Composite editors retain their subfield labels without adding headings
		try
		{
			final Map<String,AbilityParmEditor> editors = CMLib.ableParms().getEditors();
			final String exitNamesOutput = capturePrompt(editors.get("EXIT_NAMES"),"Local exit labels");
			if(exitNamesOutput.contains("Local exit labels")
			||(!exitNamesOutput.contains("Exit Noun:"))
			||(!exitNamesOutput.contains("Open Verb:"))
			||(!exitNamesOutput.contains("Close Verb:"))
			||(!exitNamesOutput.contains("Opened Text:"))
			||(!exitNamesOutput.contains("Closed Text:"))
			||(!exitNamesOutput.contains("Description:")))
				return ("Error#55: EXIT_NAMES added a heading or lost a subfield label");
			final String legacyExitNamesOutput = capturePrompt(editors.get("EXIT_NAMES"),null);
			if(!legacyExitNamesOutput.contains("Exit Noun:")||legacyExitNamesOutput.contains("Exit Words"))
				return ("Error#55: EXIT_NAMES legacy four-argument output changed");
			final String pagesCharsOutput = capturePrompt(editors.get("PAGES_CHARS"),"Local page limits");
			if(pagesCharsOutput.contains("Local page limits")
			||(!pagesCharsOutput.contains("Max Pages:"))
			||(!pagesCharsOutput.contains("Max Chars/Page:")))
				return ("Error#55: PAGES_CHARS added a heading or lost a subfield label");
			final String legacyPagesCharsOutput = capturePrompt(editors.get("PAGES_CHARS"),null);
			if(!legacyPagesCharsOutput.contains("Max Pages:")
			||(!legacyPagesCharsOutput.contains("Max Chars/Page:"))
			||legacyPagesCharsOutput.contains("Max Pgs/Chrs."))
				return ("Error#55: PAGES_CHARS legacy four-argument output changed");
			final String rideOverrideOutput = capturePrompt(editors.get("RIDE_OVERRIDE_STRS"),"Local ride strings");
			if(rideOverrideOutput.contains("Local ride strings")
			||(!rideOverrideOutput.contains("State Str:"))
			||(!rideOverrideOutput.contains("State Subject:"))
			||(!rideOverrideOutput.contains("Ride Str:"))
			||(!rideOverrideOutput.contains("Mount Str:"))
			||(!rideOverrideOutput.contains("Dismount Str:"))
			||(!rideOverrideOutput.contains("Put Str:")))
				return ("Error#55: RIDE_OVERRIDE_STRS added a heading or lost a subfield label");
			final String legacyRideOverrideOutput = capturePrompt(editors.get("RIDE_OVERRIDE_STRS"),null);
			if(!legacyRideOverrideOutput.contains("State Str:")||legacyRideOverrideOutput.contains("Ride Strings"))
				return ("Error#55: RIDE_OVERRIDE_STRS legacy four-argument output changed");
		}
		catch(final Exception e)
		{
			return ("Error#55: composite prompt labels could not be verified");
		}
		// Test 178: the Prayer_MassGrave format accepts a room ID or empty.
		final String graveFmt = CMClass.getAbility("Prayer_MassGrave").miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(graveFmt, CMLib.map().getExtendedRoomID(CMLib.map().getRandomRoom()))) != null)
			return ("Error#178a");
		if((CMLib.ableParms().testParmsFormat(graveFmt, "")) != null)
			return ("Error#178b");
		if((CMLib.ableParms().testParmsFormat(graveFmt, "No Such Area#9999")) == null)
			return ("Error#178c: the Prayer_MassGrave format should reject unresolvable room IDs");
		// Test 179: a JSON editor validates JSON documents.
		final AbilityParmEditor jsonEditor = CMLib.ableParms().getEditors().get("JSON");
		if(jsonEditor == null)
			return ("Error#179a: the JSON editor is not registered");
		if(!jsonEditor.confirmValue("{\"a\":1,\"b\":[true,null,\"x\"]}", null))
			return ("Error#179b: the JSON editor rejected a valid object");
		if(!jsonEditor.confirmValue("[1,2,3]", null))
			return ("Error#179c: the JSON editor rejected a valid array");
		if(jsonEditor.confirmValue("{\"a\":", null))
			return ("Error#179d: the JSON editor accepted malformed JSON");
		if((CMLib.ableParms().testParmsFormat("[JSON]", "{\"a\":1}")) != null)
			return ("Error#179e: '[JSON]' should accept compact JSON");
		if((CMLib.ableParms().testParmsFormat("[JSON...]", "{\"a\": 1, \"b\": [true, null]}")) != null)
			return ("Error#179f: '[JSON...]' should accept spaced JSON");
		if((CMLib.ableParms().testParmsFormat("[JSON...]", "{\"a\": 1")) == null)
			return ("Error#179g: '[JSON...]' should reject malformed JSON");
		// Test 180: an XML editor validates XML documents.
		final AbilityParmEditor xmlEditor = CMLib.ableParms().getEditors().get("XML");
		if(xmlEditor == null)
			return ("Error#180a: the XML editor is not registered");
		if(!xmlEditor.confirmValue("<FOO bar=\"1\">text</FOO>", null))
			return ("Error#180b: the XML editor rejected a valid document");
		if(!xmlEditor.confirmValue("<FOO/>", null))
			return ("Error#180c: the XML editor rejected a self-closed tag");
		if(xmlEditor.confirmValue("<FOO>", null))
			return ("Error#180d: the XML editor accepted malformed XML");
		if((CMLib.ableParms().testParmsFormat("[XML]", "<FOO/>")) != null)
			return ("Error#180e: '[XML]' should accept compact XML");
		if((CMLib.ableParms().testParmsFormat("[XML...]", "<FOO bar=\"1\">some text</FOO>")) != null)
			return ("Error#180f: '[XML...]' should accept spaced XML");
		if((CMLib.ableParms().testParmsFormat("[XML...]", "<FOO>")) == null)
			return ("Error#180g: '[XML...]' should reject malformed XML");
		// Test 181: Prayer_SacredImbuingQuest stores its state as JSON.
		final Ability sacredA = CMClass.getAbility("Prayer_SacredImbuingQuest");
		if(sacredA == null)
			return ("Error#181a: Prayer_SacredImbuingQuest is not loaded");
		final String sacredFmt = sacredA.miscTextFormat();
		if(!sacredFmt.equals("[JSON(prompt=Quest data/colh=Quest data)...]"))
			return ("Error#181b: Prayer_SacredImbuingQuest should use '[JSON(prompt=Quest data/colh=Quest data)...]', got '"+sacredFmt+"'");
		if((CMLib.ableParms().testParmsFormat(sacredFmt, "{\"ability\": \"Spell_Foo\", \"quest1\": \"Q1\", \"itemname\": \"sword\", \"itemid\": \"item1\"}")) != null)
			return ("Error#181c: Prayer_SacredImbuingQuest should accept a spaced JSON state object");
		if((CMLib.ableParms().testParmsFormat(sacredFmt, "{\"ability\": \"Spell_Foo\"")) == null)
			return ("Error#181d: Prayer_SacredImbuingQuest should reject malformed JSON");
		// Test 185: the CAN_DESCS editor validates comma lists of Ability.CAN_DESCS codes.
		final AbilityParmEditor canDescsEditor = CMLib.ableParms().getEditors().get("CAN_DESCS");
		if(canDescsEditor == null)
			return ("Error#185a: the CAN_DESCS editor is not registered");
		if(!canDescsEditor.confirmValue("MOBS", null))
			return ("Error#185b: CAN_DESCS should accept a single code");
		if(!canDescsEditor.confirmValue("MOBS,ITEMS", null))
			return ("Error#185c: CAN_DESCS should accept a comma list of codes");
		if(!canDescsEditor.confirmValue("mobs, items", null))
			return ("Error#185d: CAN_DESCS should accept mixed case and surrounding spaces");
		if(!canDescsEditor.confirmValue("", null))
			return ("Error#185e: CAN_DESCS should accept an empty list");
		if(canDescsEditor.confirmValue("BOGUS", null))
			return ("Error#185f: CAN_DESCS should reject unknown codes");
		if(canDescsEditor.confirmValue("MOBS,BOGUS", null))
			return ("Error#185g: CAN_DESCS should reject a list containing an unknown code");
		if(canDescsEditor.confirmValue("MOB", null))
			return ("Error#185h: CAN_DESCS without PLURAL should reject singular codes");
		if(canDescsEditor.confirmValue("OWNER", null))
			return ("Error#185i: CAN_DESCS should reject OWNER unless it is added");
		final String canDescsFmt = "[CAN_DESCS(prompt=Scan types/colh=Scan)]";
		if((CMLib.ableParms().testParmsFormat(canDescsFmt, "MOBS,ITEMS")) != null)
			return ("Error#185j: '[CAN_DESCS]' should accept MOBS,ITEMS");
		if((CMLib.ableParms().testParmsFormat(canDescsFmt, "MOB")) == null)
			return ("Error#185k: '[CAN_DESCS]' should reject a singular code without PLURAL");
		final String canDescsPlusFmt = "[CAN_DESCS(plural=true/prompt=Scan types/colh=Scan)]";
		if((CMLib.ableParms().testParmsFormat(canDescsPlusFmt, "MOB,ITEM")) != null)
			return ("Error#185l: '[CAN_DESCS(plural=true)]' should accept singular codes");
		if((CMLib.ableParms().testParmsFormat(canDescsPlusFmt, "ROOMZ")) == null)
			return ("Error#185m: '[CAN_DESCS(plural=true)]' should reject unknown codes");
		final String canDescsAddFmt = "[CAN_DESCS(add=OWNER,OWNERS/prompt=Scan types/colh=Scan)]";
		if((CMLib.ableParms().testParmsFormat(canDescsAddFmt, "MOBS,OWNER,OWNERS")) != null)
			return ("Error#185n: '[CAN_DESCS(add=OWNER,OWNERS)]' should accept the added codes");
		if((CMLib.ableParms().testParmsFormat(canDescsAddFmt, "OWNERZ")) == null)
			return ("Error#185o: '[CAN_DESCS(add=OWNER,OWNERS)]' should reject unknown codes");
		// Test 186: the CMATH_FORMULA editor validates CMath formulas over @x1.
		final AbilityParmEditor formulaEditor = CMLib.ableParms().getEditors().get("CMATH_FORMULA");
		if(formulaEditor == null)
			return ("Error#186a: the CMATH_FORMULA editor is not registered");
		if(!formulaEditor.confirmValue("@x1", null))
			return ("Error#186b: CMATH_FORMULA should accept a bare @x1");
		if(!formulaEditor.confirmValue("@x1*2", null))
			return ("Error#186c: CMATH_FORMULA should accept @x1*2");
		if(!formulaEditor.confirmValue("@x1/3+1", null))
			return ("Error#186d: CMATH_FORMULA should accept @x1/3+1");
		if(formulaEditor.confirmValue("", null))
			return ("Error#186e: CMATH_FORMULA should reject an empty formula");
		if(formulaEditor.confirmValue("@x1)", null))
			return ("Error#186h: CMATH_FORMULA should reject a stray close parenthesis");
		if(formulaEditor.confirmValue("(@x1", null))
			return ("Error#186i: CMATH_FORMULA should reject a missing close parenthesis");
		if(formulaEditor.confirmValue("@x12", null))
			return ("Error#186j: CMATH_FORMULA should reject an illegal variable reference");
		final String formulaFmt = "[CMATH_FORMULA(prompt=Tick formula/colh=Formula)]";
		if((CMLib.ableParms().testParmsFormat(formulaFmt, "@x1*2")) != null)
			return ("Error#186k: '[CMATH_FORMULA]' should accept @x1*2");
		// Test 204: Paladin_PlanarDefiance accepts the optional plane name editor.
		final Ability planarA = CMClass.getAbility("Paladin_PlanarDefiance");
		if(planarA == null)
			return ("Error#204a: Paladin_PlanarDefiance ability not loaded");
		final String planarFmt = planarA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(planarFmt, "")) != null)
			return ("Error#204b: the Paladin_PlanarDefiance format should accept a blank plane");
		if((CMLib.ableParms().testParmsFormat(planarFmt, "NOTAPLANE")) == null)
			return ("Error#204c: the Paladin_PlanarDefiance format should reject an unknown plane");
		final Ability planeProto = CMClass.getAbilityPrototype("StdPlanarAbility");
		if(planeProto instanceof PlanarAbility)
		{
			final List<String> planeKeys = ((PlanarAbility)planeProto).getAllPlaneKeys();
			if(planeKeys.size() > 0)
			{
				if((CMLib.ableParms().testParmsFormat(planarFmt, planeKeys.get(0))) != null)
					return ("Error#204d: the Paladin_PlanarDefiance format should accept a known plane");
			}
		}
		// Test 205: Prayer_JoyousRapture accepts NORMAL and the runtime mood choices.
		final Ability raptureA = CMClass.getAbility("Prayer_JoyousRapture");
		if(raptureA == null)
			return ("Error#205a: Prayer_JoyousRapture ability not loaded");
		final String raptureFmt = raptureA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(raptureFmt, "NORMAL")) != null)
			return ("Error#205b: the Prayer_JoyousRapture format should accept NORMAL");
		if((CMLib.ableParms().testParmsFormat(raptureFmt, "HAPPY")) != null)
			return ("Error#205d: the Prayer_JoyousRapture format should accept a generated mood choice");
		if((CMLib.ableParms().testParmsFormat(raptureFmt, "NOTAMOOD")) == null)
			return ("Error#205e: the Prayer_JoyousRapture format should reject an unknown mood");
		// Test 206: the Infuse prayers accept an empty or real deity name and reject unknown ones.
		final String deityFormat = "([DEITY(prompt=Deity Name/colh=Deity).. ])";
		final String[] infusePrayers = {
			"Prayer_InfuseBalance", "Prayer_InfuseDiscipline", "Prayer_InfuseHoliness",
			"Prayer_InfuseImpunity", "Prayer_InfuseModeration", "Prayer_InfuseUnholiness"
		};
		String realDeityName = null;
		for(final Enumeration<Deity> d=CMLib.map().deities();d.hasMoreElements();)
		{
			final Deity D=d.nextElement();
			if((D!=null)&&(D.Name().trim().length()>0))
			{
				realDeityName=D.Name();
				break;
			}
		}
		for(final String infuseID : infusePrayers)
		{
			final Ability infuseA = CMClass.getAbility(infuseID);
			if(infuseA == null)
				return ("Error#206a: ability '"+infuseID+"' is not loaded");
			final String infuseFmt = infuseA.miscTextFormat();
			if(!deityFormat.equals(infuseFmt))
				return ("Error#206b: ability '"+infuseID+"' should use '"+deityFormat+"', got '"+infuseFmt+"'");
			if((CMLib.ableParms().testParmsFormat(infuseFmt, "")) != null)
				return ("Error#206c: ability '"+infuseID+"' should accept an empty deity");
			if((CMLib.ableParms().testParmsFormat(infuseFmt, "NotARealDeity")) == null)
				return ("Error#206d: ability '"+infuseID+"' should reject an unknown deity");
			if((realDeityName != null)&&((CMLib.ableParms().testParmsFormat(infuseFmt, realDeityName))) == null)
				return ("Error#206e: ability '"+infuseID+"' should accept the deity '"+realDeityName+"'");
		}
		// Test 207: room-ID properties accept a real room, empty, and reject unknown IDs.
		final String realRoomID = CMLib.map().getExtendedRoomID(CMLib.map().getRandomRoom());
		final String[] roomIDAbilities = {"Prayer_Refuge", "Prop_SparringRoom"};
		for(final String roomID : roomIDAbilities)
		{
			final Ability ridA = CMClass.getAbility(roomID);
			if(ridA == null)
				return ("Error#207a: ability '"+roomID+"' is not loaded");
			final String ridFmt = ridA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(ridFmt, "")) != null)
				return ("Error#207b: ability '"+roomID+"' should accept an empty room");
			if((CMLib.ableParms().testParmsFormat(ridFmt, realRoomID)) != null)
				return ("Error#207c: ability '"+roomID+"' should accept the room '"+realRoomID+"'");
			if((CMLib.ableParms().testParmsFormat(ridFmt, "No Such Area#9999")) == null)
				return ("Error#207d: ability '"+roomID+"' should reject an unknown room");
		}
		// Test 208: Ranger_PlanarEnemy accepts an empty or known plane and rejects unknown ones.
		final Ability planarEnemyA = CMClass.getAbility("Ranger_PlanarEnemy");
		if(planarEnemyA == null)
			return ("Error#208a: Ranger_PlanarEnemy ability not loaded");
		final String planarEnemyFmt = planarEnemyA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(planarEnemyFmt, "")) != null)
			return ("Error#208b: the Ranger_PlanarEnemy format should accept a blank plane");
		if((CMLib.ableParms().testParmsFormat(planarEnemyFmt, "NOTAPLANE")) == null)
			return ("Error#208c: the Ranger_PlanarEnemy format should reject an unknown plane");
		final Ability planarProto2 = CMClass.getAbilityPrototype("StdPlanarAbility");
		if(planarProto2 instanceof PlanarAbility)
		{
			final List<String> planeKeys = ((PlanarAbility)planarProto2).getAllPlaneKeys();
			if(planeKeys.size() > 0)
			{
				if((CMLib.ableParms().testParmsFormat(planarEnemyFmt, planeKeys.get(0))) != null)
					return ("Error#208d: the Ranger_PlanarEnemy format should accept a known plane");
			}
		}
		// Test 209: Skill_Convert accepts an empty or real deity name and rejects unknown ones.
		final Ability convertA = CMClass.getAbility("Skill_Convert");
		if(convertA == null)
			return ("Error#209a: Skill_Convert ability not loaded");
		final String convertFmt = convertA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(convertFmt, "")) != null)
			return ("Error#209b: the Skill_Convert format should accept an empty deity");
		if((CMLib.ableParms().testParmsFormat(convertFmt, "NotARealDeity")) == null)
			return ("Error#209c: the Skill_Convert format should reject an unknown deity");
		if((realDeityName != null)&&((CMLib.ableParms().testParmsFormat(convertFmt, realDeityName))) == null)
			return ("Error#209d: the Skill_Convert format should accept the deity '"+realDeityName+"'");
		// Test 210: more room-ID abilities accept a real room, empty, and reject unknown IDs.
		final String[] roomIDAbilities2 = {"Skill_PrisonAssignment", "Spell_Cogniportive"};
		for(final String roomID : roomIDAbilities2)
		{
			final Ability ridA = CMClass.getAbility(roomID);
			if(ridA == null)
				return ("Error#210a: ability '"+roomID+"' is not loaded");
			final String ridFmt = ridA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(ridFmt, "")) != null)
				return ("Error#210b: ability '"+roomID+"' should accept an empty room");
			if((CMLib.ableParms().testParmsFormat(ridFmt, realRoomID)) != null)
				return ("Error#210c: ability '"+roomID+"' should accept the room '"+realRoomID+"'");
			if((CMLib.ableParms().testParmsFormat(ridFmt, "No Such Area#9999")) == null)
				return ("Error#210d: ability '"+roomID+"' should reject an unknown room");
		}
		// Test 211: more room-ID abilities accept a real room, empty, and reject unknown IDs.
		final String[] roomIDAbilities3 = {"Spell_Mirage", "Spell_Shelter"};
		for(final String roomID : roomIDAbilities3)
		{
			final Ability ridA = CMClass.getAbility(roomID);
			if(ridA == null)
				return ("Error#211a: ability '"+roomID+"' is not loaded");
			final String ridFmt = ridA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(ridFmt, "")) != null)
				return ("Error#211b: ability '"+roomID+"' should accept an empty room");
			if((CMLib.ableParms().testParmsFormat(ridFmt, realRoomID)) != null)
				return ("Error#211c: ability '"+roomID+"' should accept the room '"+realRoomID+"'");
			if((CMLib.ableParms().testParmsFormat(ridFmt, "No Such Area#9999")) == null)
				return ("Error#211d: ability '"+roomID+"' should reject an unknown room");
		}
		// Test 212: plane-name abilities accept an empty or known plane and reject unknown ones.
		final String[] planeAbilities = {"Spell_PlanarBubble", "Spell_PlanarDistortion", "Spell_Planarmorph", "StdPlanarAbility"};
		for(final String planeID : planeAbilities)
		{
			final Ability planeA = CMClass.getAbility(planeID);
			if(planeA == null)
				return ("Error#212a: ability '"+planeID+"' is not loaded");
			final String planeFmt = planeA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(planeFmt, "")) != null)
				return ("Error#212b: ability '"+planeID+"' should accept a blank plane");
			if((CMLib.ableParms().testParmsFormat(planeFmt, "NOTAPLANE")) == null)
				return ("Error#212c: ability '"+planeID+"' should reject an unknown plane");
			final Ability planarProto3 = CMClass.getAbilityPrototype("StdPlanarAbility");
			if(planarProto3 instanceof PlanarAbility)
			{
				final List<String> planeKeys3 = ((PlanarAbility)planarProto3).getAllPlaneKeys();
				if(planeKeys3.size() > 0)
				{
					if((CMLib.ableParms().testParmsFormat(planeFmt, planeKeys3.get(0))) != null)
						return ("Error#212d: ability '"+planeID+"' should accept a known plane");
				}
			}
		}
		// Test 213: thief room-ID abilities accept a real room, empty, and reject unknown IDs.
		final String[] roomIDAbilities4 = {"Thief_CaseJoint", "Thief_Hideout"};
		for(final String roomID : roomIDAbilities4)
		{
			final Ability ridA = CMClass.getAbility(roomID);
			if(ridA == null)
				return ("Error#213a: ability '"+roomID+"' is not loaded");
			final String ridFmt = ridA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(ridFmt, "")) != null)
				return ("Error#213b: ability '"+roomID+"' should accept an empty room");
			if((CMLib.ableParms().testParmsFormat(ridFmt, realRoomID)) != null)
				return ("Error#213c: ability '"+roomID+"' should accept the room '"+realRoomID+"'");
			if((CMLib.ableParms().testParmsFormat(ridFmt, "No Such Area#9999")) == null)
				return ("Error#213d: ability '"+roomID+"' should reject an unknown room");
		}
		// Test 214: deity-name abilities accept a real deity and reject unknown ones.
		final String[] deityAbilities = {"Thief_HereticalFaith", "Thief_MaskFaith"};
		for(final String deityID : deityAbilities)
		{
			final Ability deityA = CMClass.getAbility(deityID);
			if(deityA == null)
				return ("Error#214a: ability '"+deityID+"' is not loaded");
			final String deityFmt = deityA.miscTextFormat();
			if((CMLib.ableParms().testParmsFormat(deityFmt, "")) != null)
				return ("Error#214b: ability '"+deityID+"' should accept an empty deity");
			if((CMLib.ableParms().testParmsFormat(deityFmt, "NotADeity")) == null)
				return ("Error#214c: ability '"+deityID+"' should reject an unknown deity");
			for(final Enumeration<Deity> e=CMLib.map().deities();e.hasMoreElements();)
			{
				final Deity D=e.nextElement();
				if((CMLib.ableParms().testParmsFormat(deityFmt, D.Name())) != null)
					return ("Error#214d: ability '"+deityID+"' should accept the deity '"+D.Name()+"'");
				break;
			}
		}
		// Test 215: narrow-ledge and location-bound formats accept real map targets.
		final Ability ledgeA = CMClass.getAbility("Prop_NarrowLedge");
		if(ledgeA == null)
			return ("Error#215a: ability 'Prop_NarrowLedge' is not loaded");
		final String ledgeFmt = ledgeA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(ledgeFmt, "CHECK=16 NAME=\"the narrow ledge\" ROOM=\""+realRoomID+"\"")) != null)
			return ("Error#215b: Prop_NarrowLedge should accept the room '"+realRoomID+"'");
		if((CMLib.ableParms().testParmsFormat(ledgeFmt, "CHECK=16 NAME=\"the narrow ledge\" ROOM=\"No Such Area#9999\"")) == null)
			return ("Error#215c: Prop_NarrowLedge should reject an unknown room");
		final Ability boundA = CMClass.getAbility("Prop_LocationBound");
		if(boundA == null)
			return ("Error#215d: ability 'Prop_LocationBound' is not loaded");
		final String boundFmt = boundA.miscTextFormat();
		final String realAreaName = CMLib.map().getRandomRoom().getArea().Name();
		if((CMLib.ableParms().testParmsFormat(boundFmt, realRoomID)) != null)
			return ("Error#215e: Prop_LocationBound should accept the room '"+realRoomID+"'");
		if((CMLib.ableParms().testParmsFormat(boundFmt, realAreaName+" ;PLAYEROK")) != null)
			return ("Error#215f: Prop_LocationBound should accept the area '"+realAreaName+"'");
		if((CMLib.ableParms().testParmsFormat(boundFmt, "No Such Area#9999")) == null)
			return ("Error#215g: Prop_LocationBound should reject an unknown area");
		// Test 216: NoTeleport redirection accepts a real room and rejects an unknown one.
		final Ability noTeleA = CMClass.getAbility("Prop_NoTeleport");
		if(noTeleA == null)
			return ("Error#216a: ability 'Prop_NoTeleport' is not loaded");
		final String noTeleFmt = noTeleA.miscTextFormat();
		if((CMLib.ableParms().testParmsFormat(noTeleFmt, "NOSUMMON=TRUE REDIRECT=\""+realRoomID+"\"")) != null)
			return ("Error#216b: Prop_NoTeleport should accept the room '"+realRoomID+"'");
		if((CMLib.ableParms().testParmsFormat(noTeleFmt, "NOSUMMON=TRUE REDIRECT=\"No Such Area#9999\"")) == null)
			return ("Error#216c: Prop_NoTeleport should reject an unknown room");
		return checkParmsFormatDiagnostics();
	}

	/**
	 * Tests the diagnostics of the parms format checker.
	 *
	 * @return null if the diagnostics are all correct, or a failure message
	 */
	private String checkParmsFormatDiagnostics()
	{
		// Test 217: testParmsFormat explains the first mismatch.
		final String[][] diagnosticTests =
		{
			{ "[NUMBER];[STRING]", "5 bob", "expected ';' at position 3" },
			{ "[NUMBER];[STRING]", ";bob", "expected a number at position 1" },
			{ "[NUMBER];[STRING]", "5;", "expected a value at end of input" },
			{ "[NUMBER]", "x", "expected a number, got 'x' at position 1" },
			{ "[NUMBER]", "5 extra", "unexpected text 'extra' at position 3" },
			{ "[NUMBER];[STRING]", "5;bob extra", "unexpected text 'extra' at position 7" },
			{ "((MIN=[NUMBER])/(MAX=[NUMBER]))...", "MIN=1 MAX=r", "expected a number, got 'r' at position 11" },
			{ "((COST=(\")[CMATH_FORMULA](\")))...", "COST=abc", "expected a valid CMATH_FORMULA value, got 'abc' at position 6" },
			{ "[NUMBER][STRING]", "5bob", "expected a number, got '5bob' at position 1" },
			{ "[;/-]", "x", "expected one of ';' or '-' at position 1" },
			{ "[STRING]", "", "expected a value at end of input" },
			{ "[STRING", "abc", "malformed format: Unclosed [ at 0" },
		};
		for(final String[] row : diagnosticTests)
		{
			final String err = CMLib.ableParms().testParmsFormat(row[0], row[1]);
			if(err == null)
				return ("Error#217a: format '"+row[0]+"' accepted '"+row[1]+"'");
			if(!err.equals(row[2]))
				return ("Error#217b: format '"+row[0]+"' with '"+row[1]+"' reported '"+err+"' instead of '"+row[2]+"'");
		}
		// Test 217c: valid propositions return null, and checks are repeatable.
		if(CMLib.ableParms().testParmsFormat("[NUMBER];[STRING]", "5;bob") != null)
			return ("Error#217c: format should accept '5;bob'");
		final String firstErr = CMLib.ableParms().testParmsFormat("[NUMBER];[STRING]", "5 bob");
		final String secondErr = CMLib.ableParms().testParmsFormat("[NUMBER];[STRING]", "5 bob");
		if((firstErr == null) || (!firstErr.equals(secondErr)))
			return ("Error#217d: repeated checks reported different results");
		// Test 217e: nulls are tolerated rather than thrown.
		if(CMLib.ableParms().testParmsFormat(null, "abc") != null)
			return ("Error#217e: a null format should accept anything");
		if(CMLib.ableParms().testParmsFormat("[STRING]", null) == null)
			return ("Error#217f: a null proposition should not satisfy [STRING]");
		// Test 217g: malformed formats are reported with a recognizable prefix.
		for(final String badFmt : new String[] { "[STRING", "[NUMBER](a", "[NUMBER](a)[STRING](b", "[NUMBER]\\" })
		{
			final String badErr = CMLib.ableParms().testParmsFormat(badFmt, "5");
			if((badErr == null) || (!badErr.startsWith("malformed format: ")))
				return ("Error#217g: format '" + badFmt + "' did not report a malformed format");
		}
		return null;
	}
}
